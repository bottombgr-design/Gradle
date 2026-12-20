package org.netplatform.core.engineapi.dispatch

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netplatform.core.common.IpPrefix

class RoutePolicyTest {
    private val engines = setOf("wg", "xr")
    private fun dst(text: String) = InetAddress.getByName(text)
    private fun rule(prefix: String, engine: String) = DestinationRule(IpPrefix.parse(prefix)!!, engine)
    private fun ready(d: List<DestinationRule>, a: List<AppRule> = emptyList()) =
        (RoutePolicy.create(d, a, engines) as RoutePolicyResult.Ready)
    private fun invalid(d: List<DestinationRule>, a: List<AppRule> = emptyList()) =
        (RoutePolicy.create(d, a, engines) as RoutePolicyResult.Invalid).problems

    private fun RoutePolicy.engine(uid: Int?, to: String) = (decide(uid, dst(to)) as? RouteDecision.ToEngine)?.engineId

    @Test
    fun theLongestPrefixWins() {
        val r = ready(listOf(rule("10.0.0.0/8", "wg"), rule("10.1.0.0/16", "xr"), rule("10.1.2.3/32", "wg")))
        val p = r.policy
        assertEquals("wg", p.engine(null, "10.9.9.9"))
        assertEquals("xr", p.engine(null, "10.1.9.9"))
        assertEquals("wg", p.engine(null, "10.1.2.3"))
        assertEquals("xr", p.engine(null, "10.1.2.4"))
        assertTrue(r.warnings.isNotEmpty())
    }

    @Test
    fun nothingMatchingMeansNoRouteNeverADefault() {
        val p = ready(listOf(rule("10.0.0.0/8", "wg"))).policy
        assertEquals(RouteDecision.NoRoute, p.decide(null, dst("192.0.2.1")))
        assertEquals(RouteDecision.NoRoute, p.decide(null, dst("2001:db8::1")))
        assertEquals(RouteDecision.NoRoute, ready(emptyList()).policy.decide(null, dst("10.0.0.1")))
    }

    @Test
    fun anAppRuleBeatsADestinationRule() {
        val p = ready(listOf(rule("10.0.0.0/8", "wg")), listOf(AppRule(10123, "xr"))).policy
        assertTrue(p.hasAppRules)
        assertEquals(RouteDecision.ToEngine("xr", byApp = true), p.decide(10123, dst("10.1.1.1")))
        assertEquals(RouteDecision.ToEngine("wg", byApp = false), p.decide(10124, dst("10.1.1.1")))
        assertEquals(RouteDecision.ToEngine("wg", byApp = false), p.decide(null, dst("10.1.1.1")))
        // The app rule also decides for a destination no destination rule covers.
        assertEquals("xr", p.engine(10123, "192.0.2.1"))
    }

    @Test
    fun prefixesAreComparedBitByBitIncludingNonByteAlignedOnes() {
        val p = ready(listOf(rule("172.16.0.0/12", "wg"), rule("fd00::/8", "xr"), rule("2001:db8::/33", "wg"))).policy
        assertEquals("wg", p.engine(null, "172.31.255.255"))
        assertEquals(null, p.engine(null, "172.32.0.0"))
        assertEquals("xr", p.engine(null, "fdff::1"))
        assertEquals(null, p.engine(null, "fe00::1"))
        assertEquals("wg", p.engine(null, "2001:db8:7fff::1"))
        assertEquals(null, p.engine(null, "2001:db8:8000::1"))
    }

    @Test
    fun hostBitsInThePrefixAreIgnored() {
        assertEquals("wg", ready(listOf(rule("10.1.2.3/8", "wg"))).policy.engine(null, "10.200.0.1"))
    }

    @Test
    fun aZeroLengthPrefixIsACatchAllOnlyWhenTheCallerAsksForIt() {
        assertEquals("wg", ready(listOf(rule("0.0.0.0/0", "wg"))).policy.engine(null, "203.0.113.1"))
    }

    @Test
    fun conflictsAreRefusedWithoutQuotingAddresses() {
        val same = invalid(listOf(rule("10.0.0.0/8", "wg"), rule("10.0.0.0/8", "xr")))
        assertEquals(listOf("Two engines are assigned to the same destination range"), same)
        assertTrue(invalid(emptyList(), listOf(AppRule(1, "wg"), AppRule(1, "xr"))).single().contains("same app"))
        assertTrue(invalid(listOf(rule("10.0.0.0/8", "nope"))).single().contains("not running"))
        assertTrue(invalid(emptyList(), listOf(AppRule(1, "nope"))).single().contains("not running"))
    }

    @Test
    fun duplicatesOfTheSameRuleAreHarmless() {
        ready(listOf(rule("10.0.0.0/8", "wg"), rule("10.0.0.0/8", "wg")), listOf(AppRule(1, "xr"), AppRule(1, "xr")))
    }

    @Test
    fun invalidPrefixesAreRefused() {
        for (bad in listOf(IpPrefix("example.org", 24), IpPrefix("10.0.0.0", 33), IpPrefix("10.0.0.0", -1), IpPrefix("::ffff:10.0.0.0", 96), IpPrefix("", 8))) {
            val problems = invalid(listOf(DestinationRule(bad, "wg")))
            assertTrue(bad.toString(), problems.single().contains("invalid"))
            assertTrue(!problems.single().contains("example"))
        }
    }

    @Test
    fun theNumberOfRulesIsLimited() {
        val many = (0 until RoutePolicy.MAX_RULES + 1).map { AppRule(it, "wg") }
        assertTrue(RoutePolicy.create(emptyList(), many, engines) is RoutePolicyResult.Invalid)
    }
}
