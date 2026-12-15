package org.netplatform.engines.wireguard


import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netplatform.core.security.Redactor

class WireGuardExporterTest {
    private val withPsk = TestProfiles.profile(
        TestProfiles.config(peer = "PublicKey = ${TestProfiles.PEER}\nPresharedKey = ${TestProfiles.PEER_2}\nEndpoint = [2001:db8::1]:51820\nAllowedIPs = 10.0.0.0/24, ::/0"),
    )

    @Test
    fun exportWithSecretsRoundTrips() {
        val text = WireGuardConfigExporter.export(withPsk, includeSecrets = true)
        val again = (WireGuardConfigParser.parse("p1", "Test", text) as ParseOutcome.Success).profile
        assertEquals(withPsk, again)
    }

    @Test
    fun exportWithoutSecretsRevealsNone() {
        val text = WireGuardConfigExporter.export(withPsk, includeSecrets = false)
        assertFalse(text.contains(TestProfiles.PRIVATE))
        assertFalse(text.contains(TestProfiles.PEER_2))
        assertTrue(text.contains(Redactor.MASK))
        assertTrue(text.contains(TestProfiles.PEER)) // public keys are not secret
    }

    @Test
    fun printingAProfileRevealsNoSecret() {
        val printed = withPsk.toString()
        assertFalse(printed.contains(TestProfiles.PRIVATE))
        assertFalse(printed.contains(TestProfiles.PEER_2))
    }

    @Test
    fun profilesAreIndependentValues() {
        val a = TestProfiles.profile()
        val b = a.copy(profileId = "other", iface = a.iface.copy(mtu = 1380))
        assertEquals(1420, a.iface.mtu)
        assertEquals(1380, b.iface.mtu)
    }
}
