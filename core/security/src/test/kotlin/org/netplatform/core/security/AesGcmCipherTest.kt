package org.netplatform.core.security


import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class AesGcmCipherTest {
    private fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val aad = "context".toByteArray()
    private val plain = "PrivateKey = very secret".toByteArray()

    @Test
    fun roundTrip() {
        val c = AesGcmCipher(newKey())
        assertArrayEquals(plain, c.decrypt(c.encrypt(plain, aad), aad))
        assertArrayEquals(ByteArray(0), c.decrypt(c.encrypt(ByteArray(0), aad), aad))
    }

    @Test
    fun everyEncryptionUsesAFreshIvAndHidesThePlaintext() {
        val c = AesGcmCipher(newKey())
        val a = c.encrypt(plain, aad)
        val b = c.encrypt(plain, aad)
        assertFalse(a.contentEquals(b))
        assertFalse(String(a, Charsets.ISO_8859_1).contains("secret"))
        assertEquals(1 + 12 + plain.size + 16, a.size)
    }

    @Test
    fun anyChangedByteIsDetected() {
        val c = AesGcmCipher(newKey())
        val blob = c.encrypt(plain, aad)
        for (i in blob.indices) {
            val bad = blob.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertThrows("byte $i", CipherException::class.java) { c.decrypt(bad, aad) }
        }
    }

    @Test
    fun wrongKeyWrongContextAndTruncationAreRejected() {
        val c = AesGcmCipher(newKey())
        val blob = c.encrypt(plain, aad)
        assertThrows(CipherException::class.java) { AesGcmCipher(newKey()).decrypt(blob, aad) }
        assertThrows(CipherException::class.java) { c.decrypt(blob, "other".toByteArray()) }
        assertThrows(CipherException::class.java) { c.decrypt(blob.copyOf(blob.size - 1), aad) }
        assertThrows(CipherException::class.java) { c.decrypt(ByteArray(5), aad) }
    }
}
