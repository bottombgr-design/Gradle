package org.netplatform.core.vpnservice

import java.util.concurrent.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netplatform.core.common.IpPrefix
import org.netplatform.core.common.TunConfig
import org.netplatform.core.engineapi.IpPacketPort
import org.netplatform.core.engineapi.dispatch.AppRule

class DispatchingTunnelPlanTest {
    private class Port : IpPacketPort {
        override fun send(packet: ByteArray, length: Int) = true
        override fun receive(buffer: ByteArray, timeoutMillis: Long) = 0
    }

    private class FakePlan(
        addresses: List<String>,
        routes: List<String>,
        mtu: Int = 1400,
        override val sourceAddressMatters: Boolean = true,
        private val result: () -> EngineStartResult = { EngineStartResult.Started(Port()) },
        private val failOnStop: Boolean = false,
    ) : EngineTunnelPlan {
        override val tunConfig = TunConfig(mtu, addresses.map { IpPrefix.parse(it)!! }, routes.map { IpPrefix.parse(it)!! })
        var starts = 0
        var stops = 0
        override suspend fun start(services: TunnelServices): EngineStartResult { starts++; return result() }
        override suspend fun stop() { stops++; if (failOnStop) error("boom") }
    }

    private val services = object : TunnelServices {
        override fun protect(fd: Int) = true
        override suspend fun resolve(host: String): List<String>? = null
    }

    private val wg = { FakePlan(listOf("10.9.0.1/32"), listOf("10.1.0.0/16"), mtu = 1420) }
    private val xr = { FakePlan(listOf("198.18.0.1/32"), listOf("10.2.0.0/16"), sourceAddressMatters = false) }

    private fun ready(vararg lanes: LanePlan, apps: List<AppRule> = emptyList()) =
        DispatchingTunnelPlan.create(lanes.toList(), apps) as DispatchingPlanResult.Ready

    private fun rejected(vararg lanes: LanePlan, apps: List<AppRule> = emptyList()) =
        (DispatchingTunnelPlan.create(lanes.toList(), apps) as DispatchingPlanResult.Rejected).reason

    @Test
    fun theTunnelCombinesAddressesRoutesAndTheSmallestMtu() {
        val r = ready(LanePlan("xray", xr()), LanePlan("wireguard", wg()))
        val c = r.plan.tunConfig
        assertEquals(1400, c.mtu)
        // The engine that checks the source address comes first, so the system uses its address.
        assertEquals(listOf("10.9.0.1", "198.18.0.1"), c.addresses.map { it.address })
        assertEquals(setOf("10.1.0.0", "10.2.0.0"), c.routes.map { it.address }.toSet())
    }

    @Test
    fun startingRunsEveryEngineAndHandsOverAllPortsAndThePolicy() = runBlocking {
        val a = wg(); val b = xr()
        val r = ready(LanePlan("wireguard", a), LanePlan("xray", b)).plan.start(services) as EngineStartResult.StartedLanes
        assertEquals(listOf("wireguard", "xray"), r.lanes.keys.toList())
        assertEquals(1, a.starts)
        assertEquals(1, b.starts)
        assertTrue(r.policy.decide(null, java.net.InetAddress.getByName("10.2.3.4")).toString().contains("xray"))
    }

    @Test
    fun ifOneEngineFailsToStartTheOthersAreStoppedAndTheStartFails() = runBlocking {
        val a = wg()
        val b = FakePlan(listOf("198.18.0.1/32"), listOf("10.2.0.0/16"), sourceAddressMatters = false, result = { EngineStartResult.Failed("no server") })
        val plan = ready(LanePlan("wireguard", a), LanePlan("xray", b)).plan
        val r = plan.start(services) as EngineStartResult.Failed
        assertEquals("The xray engine did not start: no server", r.message)
        assertEquals(1, a.stops)
        assertEquals(1, b.stops)
    }

    @Test
    fun stopStopsEveryEngineEvenIfOneThrowsAndIsRepeatable() = runBlocking {
        val a = FakePlan(listOf("10.9.0.1/32"), listOf("10.1.0.0/16"), failOnStop = true)
        val b = xr()
        val plan = ready(LanePlan("wireguard", a), LanePlan("xray", b)).plan
        plan.start(services)
        plan.stop()
        plan.stop()
        assertEquals(2, a.stops)
        assertEquals(2, b.stops)
    }

    @Test
    fun aStartAfterStopDoesNothing() = runBlocking {
        val a = wg()
        val plan = ready(LanePlan("wireguard", a), LanePlan("xray", xr())).plan
        plan.stop()
        assertTrue(plan.start(services) is EngineStartResult.Failed)
        assertEquals(0, a.starts)
    }

    @Test
    fun twoEnginesThatNeedDifferentAddressesCannotRunTogether() {
        val other = FakePlan(listOf("10.8.0.1/32"), listOf("10.3.0.0/16"))
        assertTrue(rejected(LanePlan("a", wg()), LanePlan("b", other)).contains("address translation"))
        // The same address is fine.
        ready(LanePlan("a", wg()), LanePlan("b", FakePlan(listOf("10.9.0.1/32"), listOf("10.3.0.0/16"))))
    }

    @Test
    fun conflictsAndBadInputAreRejected() {
        val clash = FakePlan(listOf("198.18.0.1/32"), listOf("10.1.0.0/16"), sourceAddressMatters = false)
        assertTrue(rejected(LanePlan("wireguard", wg()), LanePlan("xray", clash)).contains("same destination range"))
        assertTrue(rejected(LanePlan("same", wg()), LanePlan("same", xr())).contains("own name"))
        assertTrue(rejected(LanePlan(" ", wg())).contains("own name"))
        assertTrue((DispatchingTunnelPlan.create(emptyList()) as DispatchingPlanResult.Rejected).reason.contains("No engine"))
        assertTrue(rejected(LanePlan("wireguard", wg()), LanePlan("xray", xr()), apps = listOf(AppRule(1, "nope"))).contains("not running"))
    }

    @Test
    fun theCombinedTunnelStillRefusesWideRoutes() {
        val wide = FakePlan(listOf("10.9.0.1/32"), listOf("0.0.0.0/0"))
        assertTrue(rejected(LanePlan("a", wide), LanePlan("b", xr())).contains("kill switch"))
    }

    @Test
    fun overlappingRangesForDifferentEnginesAreAllowedWithAWarning() {
        val narrow = FakePlan(listOf("198.18.0.1/32"), listOf("10.1.5.0/24"), sourceAddressMatters = false)
        val r = ready(LanePlan("wireguard", wg()), LanePlan("xray", narrow))
        assertFalse(r.warnings.isEmpty())
    }

    @Test
    fun anEnginePlanThatReturnsLanesIsRefused() = runBlocking {
        val nested = FakePlan(listOf("10.9.0.1/32"), listOf("10.1.0.0/16"), result = {
            EngineStartResult.StartedLanes(emptyMap(), (org.netplatform.core.engineapi.dispatch.RoutePolicy.create(emptyList(), emptyList(), emptySet()) as org.netplatform.core.engineapi.dispatch.RoutePolicyResult.Ready).policy) { null }
        })
        val r = ready(LanePlan("a", nested), LanePlan("b", xr())).plan.start(services)
        assertTrue(r is EngineStartResult.Failed)
    }
}
