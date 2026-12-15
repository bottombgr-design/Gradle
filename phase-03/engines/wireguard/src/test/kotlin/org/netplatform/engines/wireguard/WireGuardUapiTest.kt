package org.netplatform.engines.wireguard


import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netplatform.core.common.IpPrefix

class WireGuardUapiTest {
    @Test
    fun hexOfKnownKey() {
        // 32 bytes 0x00..0x1f
        val key = java.util.Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })
        assertEquals((0 until 32).joinToString("") { "%02x".format(it) }, WireGuardUapi.hex(key))
        assertEquals("00".repeat(32), WireGuardUapi.hex("A".repeat(43) + "="))
    }

    private val profile = TestProfiles.profile(
        TestProfiles.config(
            iface = "PrivateKey = ${TestProfiles.PRIVATE}\nAddress = 10.0.0.2/32\nListenPort = 4000",
            peer = "PublicKey = ${TestProfiles.PEER}\nPresharedKey = ${TestProfiles.PEER_2}\nEndpoint = vpn.example.com:51820\nAllowedIPs = 10.0.0.0/24, ::/0\nPersistentKeepalive = 25",
        ),
    )

    @Test
    fun buildsPeerBlocksInTheRightOrder() {
        val lines = WireGuardUapi.build(profile, mapOf(0 to "203.0.113.9:51820")).lines().filter { it.isNotEmpty() }
        assertEquals("private_key=${WireGuardUapi.hex(TestProfiles.PRIVATE)}", lines[0])
        assertEquals(listOf("listen_port=4000", "replace_peers=true"), lines.subList(1, 3))
        assertEquals("public_key=${WireGuardUapi.hex(TestProfiles.PEER)}", lines[3])
        assertTrue("endpoint=203.0.113.9:51820" in lines)
        assertTrue("persistent_keepalive_interval=25" in lines)
        // Allowed IPs must be replaced before they are added, or old ones would linger.
        assertTrue(lines.indexOf("replace_allowed_ips=true") < lines.indexOf("allowed_ip=10.0.0.0/24"))
        assertTrue("allowed_ip=::/0" in lines)
    }

    @Test
    fun containsNoBase64AndOmitsUnresolvedEndpoints() {
        val text = WireGuardUapi.build(profile, emptyMap())
        assertFalse(text.contains(TestProfiles.PRIVATE))
        assertFalse(text.contains(TestProfiles.PEER))
        assertFalse(text.contains("endpoint="))
        assertFalse(text.contains("vpn.example.com"))
    }

    @Test
    fun secretHexCoversEveryKey() {
        assertEquals(
            setOf(WireGuardUapi.hex(TestProfiles.PRIVATE), WireGuardUapi.hex(TestProfiles.PEER_2)),
            WireGuardUapi.secretHex(profile).filter { it.length == 64 }.toSet(),
        )
        assertTrue(profile.iface.addresses.contains(IpPrefix("10.0.0.2", 32)))
    }

    @Test
    fun statisticsAreSummedAndHandshakeIsTheNewest() {
        val now = 2_000_000_000_000L
        val text = """
            public_key=aa
            rx_bytes=100
            tx_bytes=10
            last_handshake_time_sec=1999999990
            last_handshake_time_nsec=500000000
            public_key=bb
            rx_bytes=1
            tx_bytes=2
            last_handshake_time_sec=1999999000
            last_handshake_time_nsec=0
            errno=0
        """.trimIndent()
        val s = WireGuardUapi.parseStatistics(text, now)
        assertEquals(101L, s.receivedBytes)
        assertEquals(12L, s.sentBytes)
        assertEquals(1_999_999_990_500L, s.lastHandshakeAtMillis)
    }

    @Test
    fun neverHandshakenOrFutureOrGarbageGivesNoHandshake() {
        val now = 1_000_000_000_000L
        assertNull(WireGuardUapi.parseStatistics("last_handshake_time_sec=0\nlast_handshake_time_nsec=0", now).lastHandshakeAtMillis)
        assertNull(WireGuardUapi.parseStatistics("last_handshake_time_sec=9999999999\nlast_handshake_time_nsec=0", now).lastHandshakeAtMillis)
        val s = WireGuardUapi.parseStatistics("rx_bytes=abc\ntx_bytes=\nnonsense", now)
        assertEquals(0L, s.receivedBytes)
        assertNull(s.lastHandshakeAtMillis)
    }
}
