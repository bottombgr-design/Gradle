package org.netplatform.core.common


import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TunConfigTest {
    @Test
    fun testRangeConfigurationIsNarrow() {
        assertTrue(TunConfig.TestRangeOnly.capturesOnlyNarrowRanges())
        assertTrue(TunConfig.TestRangeOnly.routes.any { it.isIpv6 })
        assertTrue(TunConfig.TestRangeOnly.routes.any { !it.isIpv6 })
    }

    @Test
    fun defaultRoutesAreRejected() {
        val v4 = TunConfig(1500, emptyList(), listOf(IpPrefix("0.0.0.0", 0)))
        val v6 = TunConfig(1500, emptyList(), listOf(IpPrefix("::", 0)))
        assertFalse(v4.capturesOnlyNarrowRanges())
        assertFalse(v6.capturesOnlyNarrowRanges())
    }

    @Test
    fun broadButNotDefaultRoutesAreRejected() {
        assertFalse(TunConfig(1500, emptyList(), listOf(IpPrefix("10.0.0.0", 8))).capturesOnlyNarrowRanges())
        assertFalse(TunConfig(1500, emptyList(), listOf(IpPrefix("2000::", 3))).capturesOnlyNarrowRanges())
    }

    private val addr = listOf(IpPrefix("10.9.0.1", 32))
    private fun forEngine(routes: List<IpPrefix>, mtu: Int = 1420, addresses: List<IpPrefix> = addr) =
        TunConfig.forEngine(mtu, addresses, routes)

    @Test
    fun engineTunnelAcceptsNarrowRoutesAndRemovesDuplicates() {
        val r = forEngine(listOf(IpPrefix("10.9.0.2", 32), IpPrefix("10.9.0.2", 32), IpPrefix("192.168.0.0", 16)))
        val ready = r as EngineTunResult.Ready
        assertEquals(2, ready.config.routes.size)
        assertEquals(1420, ready.config.mtu)
    }

    @Test
    fun engineTunnelRefusesFullTunnelAndHugeRoutesWithAnExplanation() {
        listOf(
            IpPrefix("0.0.0.0", 0), IpPrefix("::", 0), IpPrefix("0.0.0.0", 1), IpPrefix("128.0.0.0", 1),
            IpPrefix("8.0.0.0", 7), IpPrefix("2000::", 3),
        ).forEach {
            val r = forEngine(listOf(IpPrefix("10.9.0.2", 32), it))
            assertTrue("$it must be refused", r is EngineTunResult.Rejected)
            assertTrue((r as EngineTunResult.Rejected).reason.contains("kill switch"))
        }
        assertTrue(forEngine(listOf(IpPrefix("10.0.0.0", 8))) is EngineTunResult.Ready)
        assertTrue(forEngine(listOf(IpPrefix("fc00::", 16))) is EngineTunResult.Ready)
    }

    @Test
    fun engineTunnelNeedsAddressesRoutesAndASaneMtu() {
        assertTrue(forEngine(emptyList()) is EngineTunResult.Rejected)
        assertTrue(forEngine(listOf(IpPrefix("10.9.0.2", 32)), addresses = emptyList()) is EngineTunResult.Rejected)
        assertTrue(forEngine(listOf(IpPrefix("10.9.0.2", 32)), mtu = 1279) is EngineTunResult.Rejected)
        assertTrue(forEngine(listOf(IpPrefix("10.9.0.2", 32)), mtu = 1501) is EngineTunResult.Rejected)
        assertTrue(forEngine(listOf(IpPrefix("10.9.0.2", 32)), mtu = 1280) is EngineTunResult.Ready)
    }

    @Test
    fun engineTunnelLimitsTheNumberOfRoutes() {
        val many = (0..TunConfig.MAX_ENGINE_ROUTES).map { IpPrefix("10.${it / 256}.${it % 256}.0", 24) }
        assertTrue(forEngine(many) is EngineTunResult.Rejected)
        assertTrue(forEngine(many.drop(1)) is EngineTunResult.Ready)
    }
}
