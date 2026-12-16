package org.netplatform.engines.wireguard


import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WireGuardValidatorTest {
    @Test
    fun keys() {
        assertTrue(WireGuardValidator.isValidKey(TestProfiles.PRIVATE))
        listOf(
            "", "short", TestProfiles.PRIVATE.dropLast(1), TestProfiles.PRIVATE + "A",
            TestProfiles.PRIVATE.replace('+', '-'), "A".repeat(43) + "B=", " " + TestProfiles.PRIVATE,
        ).forEach { assertFalse(it, WireGuardValidator.isValidKey(it)) }
        // The final character must be canonical: "AAAA...AB=" would decode but not re-encode identically.
        assertFalse(WireGuardValidator.isValidKey("A".repeat(42) + "B="))
        assertTrue(WireGuardValidator.isValidKey("A".repeat(43) + "="))
    }

    @Test
    fun endpoints() {
        assertEquals(Endpoint("203.0.113.5", 51820), WireGuardValidator.parseEndpoint("203.0.113.5:51820"))
        assertEquals(Endpoint("vpn.example.com", 443), WireGuardValidator.parseEndpoint("vpn.example.com:443"))
        assertEquals(Endpoint("2001:db8::1", 51820), WireGuardValidator.parseEndpoint("[2001:db8::1]:51820"))
        listOf("host", "host:0", "host:65536", "host:", "host:12a", ":51820", "2001:db8::1:51820", "[2001:db8::1]51820",
            "[nothex]:1", "256.1.1.1:5", "-bad.example:5", "a..b:5", "exa mple.com:5", "1.2.3:5").forEach {
            assertNull(it, WireGuardValidator.parseEndpoint(it))
        }
    }

    @Test
    fun mtuBounds() {
        assertTrue(WireGuardValidator.isValidMtu(1280) && WireGuardValidator.isValidMtu(1500))
        assertFalse(WireGuardValidator.isValidMtu(1279) || WireGuardValidator.isValidMtu(1501))
    }
}
