package org.netplatform.core.common


import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IpLiteralTest {
    @Test
    fun ipv4() {
        assertTrue(IpLiteral.isIpv4("10.0.0.2"))
        assertTrue(IpLiteral.isIpv4("255.255.255.255"))
        listOf("256.1.1.1", "1.2.3", "1.2.3.4.5", "01.2.3.4", "1.2.3.-4", " 1.2.3.4", "example.com", "").forEach {
            assertFalse(it, IpLiteral.isIpv4(it))
        }
    }

    @Test
    fun ipv6() {
        listOf("::1", "fd00::2", "2001:db8::", "::ffff:1.2.3.4", "fe80:0:0:0:0:0:0:1").forEach {
            assertTrue(it, IpLiteral.isIpv6(it))
        }
        listOf("1:2", "12345::1", "::g", "example.com", "1.2.3.4", "").forEach {
            assertFalse(it, IpLiteral.isIpv6(it))
        }
    }

    @Test
    fun prefixParsing() {
        assertEquals(IpPrefix("10.0.0.0", 24), IpPrefix.parse("10.0.0.0/24"))
        assertEquals(IpPrefix("10.0.0.1", 32), IpPrefix.parse("10.0.0.1"))
        assertEquals(IpPrefix("::", 0), IpPrefix.parse("::/0"))
        assertEquals(IpPrefix("fd00::1", 128), IpPrefix.parse("fd00::1"))
        listOf("10.0.0.0/33", "::/129", "10.0.0.0/", "10.0.0.0/+8", "10.0.0.0/-1", "10.0.0.0/8/8", "host/24", "/24").forEach {
            assertNull(it, IpPrefix.parse(it))
        }
    }
}
