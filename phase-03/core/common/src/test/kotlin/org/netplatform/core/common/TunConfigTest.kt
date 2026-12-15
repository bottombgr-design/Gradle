package org.netplatform.core.common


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
}
