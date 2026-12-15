package org.netplatform.core.security


import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactorTest {
    private val key = "yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk="

    @Test
    fun keyedValuesAreMasked() {
        val out = Redactor.redact("PrivateKey = $key\nPresharedKey: abc123xyz\npassword=hunter22 ok")
        assertFalse(out.contains(key))
        assertFalse(out.contains("abc123xyz"))
        assertFalse(out.contains("hunter22"))
        assertTrue(out.contains("PrivateKey = " + Redactor.MASK))
        assertTrue(out.endsWith("ok"))
    }

    @Test
    fun bareBase64KeysAreMasked() {
        assertEquals("peer ${Redactor.MASK} connected", Redactor.redact("peer $key connected"))
    }

    @Test
    fun urlsAreMasked() {
        val out = Redactor.redact("GET https://user:pw123@example.com/sub?token=abcdef&x=1 and ?key=zzz")
        assertFalse(out.contains("pw123"))
        assertFalse(out.contains("abcdef"))
        assertFalse(out.contains("zzz"))
        assertTrue(out.contains("x=1"))
    }

    @Test
    fun authorizationHeadersAreMasked() {
        val out = Redactor.redact("Authorization: Bearer abc.def.ghi")
        assertFalse(out.contains("abc.def.ghi"))
        assertFalse(out.contains("Bearer abc"))
    }

    @Test
    fun knownSecretsAreMaskedAnywhere() {
        assertEquals("a ${Redactor.MASK} b ${Redactor.MASK}", Redactor.redact("a s3cr3t-value b s3cr3t-value", listOf("s3cr3t-value")))
    }

    @Test
    fun shortKnownSecretsAreIgnoredAndPlainTextSurvives() {
        assertEquals("a b c", Redactor.redact("a b c", listOf("b")))
        assertEquals("Handshake completed in 42 ms", Redactor.redact("Handshake completed in 42 ms"))
    }

    @Test
    fun secretNeverPrintsItsValue() {
        val s = Secret("topsecretvalue")
        assertEquals(Redactor.MASK, s.toString())
        assertFalse("value=$s data=${listOf(s)}".contains("topsecretvalue"))
        assertEquals("topsecretvalue", s.reveal())
        assertEquals(Secret("x1"), Secret("x1"))
        assertFalse(Secret("x1") == Secret("x2"))
    }
}
