package org.netplatform.core.security


import java.io.IOException
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class CipherException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Authenticated encryption of small blobs. [aad] is authenticated but not stored. */
interface SecretCipher {
    fun encrypt(plain: ByteArray, aad: ByteArray): ByteArray

    /** Throws [CipherException] if the blob was altered, truncated, or made with another key or [aad]. */
    fun decrypt(blob: ByteArray, aad: ByteArray): ByteArray
}

/**
 * AES-256-GCM. Blob layout: version byte, 12 byte IV, ciphertext with 16 byte tag. The IV is
 * always chosen by the provider, which is what the Android Keystore requires and also
 * guarantees a fresh random IV for every message.
 */
class AesGcmCipher(private val key: SecretKey) : SecretCipher {
    override fun encrypt(plain: ByteArray, aad: ByteArray): ByteArray {
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(aad)
            val iv = cipher.iv
            check(iv.size == IV_BYTES) { "Unexpected IV size" }
            return byteArrayOf(VERSION) + iv + cipher.doFinal(plain)
        } catch (e: GeneralSecurityException) {
            throw CipherException("Encryption failed", e)
        }
    }

    override fun decrypt(blob: ByteArray, aad: ByteArray): ByteArray {
        if (blob.size < 1 + IV_BYTES + TAG_BYTES) throw CipherException("Blob is too short")
        if (blob[0] != VERSION) throw CipherException("Unknown blob version")
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, blob, 1, IV_BYTES))
            cipher.updateAAD(aad)
            return cipher.doFinal(blob, 1 + IV_BYTES, blob.size - 1 - IV_BYTES)
        } catch (e: GeneralSecurityException) {
            // Deliberately vague: the reason must not help an attacker.
            throw CipherException("Decryption failed", e)
        }
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val VERSION: Byte = 1
        const val IV_BYTES = 12
        const val TAG_BYTES = 16
    }
}
