package com.recipeapp.core.keys

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.recipeapp.core.importing.KeyVault
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * The API key, sealed with an AES-256-GCM key that lives in the AndroidKeyStore (no user-auth requirement) and kept
 * as base64(IV + ciphertext) in a private preferences file. If it can't be opened it is deleted and reported absent.
 * Phone-checklist only: Robolectric has no AndroidKeyStore.
 */
class AndroidKeyVault(context: Context) : KeyVault {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val sealer = GcmSealer(::keystoreKey)

    override fun apiKey(): String? {
        val sealed = prefs.getString(ENTRY, null) ?: return null
        val plain = try {
            sealer.open(sealed)
        } catch (e: java.security.GeneralSecurityException) {
            null // keystore refused the key (e.g. invalidated)
        }
        if (plain == null) clear()
        return plain
    }

    override fun save(key: String) {
        val trimmed = key.trim()
        require(trimmed.isNotEmpty()) { "The key is empty." }
        check(prefs.edit().putString(ENTRY, sealer.seal(trimmed)).commit()) { "Could not store the key." }
    }

    override fun clear() {
        prefs.edit().remove(ENTRY).commit()
    }

    override fun toString() = "AndroidKeyVault(redacted)"

    private fun keystoreKey(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "parse-and-parsley-gemini"
        const val PREFS = "parse_and_parsley_keys"
        const val ENTRY = "gemini_api_key"
    }
}
