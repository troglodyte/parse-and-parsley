package com.recipeapp.core.keys

import java.security.GeneralSecurityException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-GCM sealing of one short secret as base64(IV + ciphertext). The [key] lookup is injected: Android passes its
 * Keystore key, tests pass a software key. Failures are reported as null, never with details, so no secret can leak
 * through a message.
 */
class GcmSealer(private val key: () -> SecretKey) {

    fun seal(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key()) // the provider generates a fresh random IV
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(cipher.iv + ct)
    }

    /** Null when [sealed] is corrupt or the key no longer matches. */
    fun open(sealed: String): String? = try {
        val raw = Base64.getDecoder().decode(sealed)
        if (raw.size <= IV_BYTES) {
            null
        } else {
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, raw, 0, IV_BYTES))
            String(cipher.doFinal(raw, IV_BYTES, raw.size - IV_BYTES), Charsets.UTF_8)
        }
    } catch (e: GeneralSecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    override fun toString() = "GcmSealer(redacted)"

    private companion object {
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
