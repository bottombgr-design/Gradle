package org.netplatform.core.engineapi.dispatch

import java.util.Collections
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netplatform.core.common.IpPrefix

class DispatcherObserverTest {
    private class Recorder : FlowObserver {
        val decided = Collections.synchronizedList(mutableListOf<List<Any?>>())
        val packets = Collections.synchronizedList(mutableListOf<Triple<FlowKey, Boolean, PacketOutcome>>())
        override fun onFlowDecided(key: FlowKey, uid: Int?, laneId: String?, byApp: Boolean) { decided += listOf(key, uid, laneId, byApp) }
        override fun onPacket(key: FlowKey, uplink: Boolean, outcome: PacketOutcome, packet: ByteArray, length: Int) { packets += Triple(key, uplink, outcome) }
    }

    private val wg = FakePort()
    private val out = TunnelOutput()
    private var dispatcher: Dispatcher? = null

    @After fun tearDown() { dispatcher?.stop() }

    private fun build(apps: List<AppRule> = emptyList(), owner: Int? = 10123, observer: FlowObserver?, ports: Map<String, org.netplatform.core.engineapi.IpPacketPort> = mapOf("wg" to wg)): Dispatcher {
        val rules = listOf(DestinationRule(IpPrefix.parse("10.1.0.0/16")!!, "wg"))
        val policy = (RoutePolicy.create(rules, apps, ports.keys) as RoutePolicyResult.Ready).policy
        return Dispatcher(ports, out, policy, { owner }, { _, _ -> }, pollMillis = 10, observer = observer).also { dispatcher = it; it.start() }
    }

    private fun feed(d: Dispatcher, p: ByteArray) = d.uplink.onPacket(Packets.info(p), p, p.size)

    @Test fun reportsDecisionsUplinkAndDownlinkWithTheAppSideKey() {
        val rec = Recorder()
        val d = build(observer = rec)
        val up = Packets.udp("10.9.0.1", "10.1.0.5", 4000, 53)
        feed(d, up); feed(d, up)
        assertEquals(1, rec.decided.size)
        assertEquals(listOf(10123, "wg", false), rec.decided[0].drop(1))
        wg.deliver(Packets.udp("10.1.0.5", "10.9.0.1", 53, 4000))
        awaitUntil("downlink observed") { rec.packets.any { !it.second } }
        val down = rec.packets.first { !it.second }
        assertEquals(rec.packets.first { it.second }.first, down.first) // same key both ways
        assertEquals(PacketOutcome.FORWARDED, down.third)
    }

    @Test fun reportsRefusalsWithTheirReason() {
        val rec = Recorder()
        val d = build(observer = rec)
        feed(d, Packets.udp("10.9.0.1", "172.16.0.1", 4000, 53))
        assertEquals(PacketOutcome.NO_ROUTE, rec.packets.single().third)
        assertEquals(null, rec.decided.single()[2])
        val rec2 = Recorder()
        val d2 = build(apps = listOf(AppRule(1, "wg")), owner = null, observer = rec2)
        feed(d2, Packets.udp("10.9.0.1", "10.1.0.5", 4000, 53))
        assertEquals(PacketOutcome.OWNER_UNKNOWN, rec2.packets.single().third)
        assertTrue(rec2.decided.isEmpty())
    }

    @Test fun anObserverThatThrowsCannotStopForwarding() {
        val d = build(observer = object : FlowObserver {
            override fun onFlowDecided(key: FlowKey, uid: Int?, laneId: String?, byApp: Boolean) = throw IllegalStateException("boom")
            override fun onPacket(key: FlowKey, uplink: Boolean, outcome: PacketOutcome, packet: ByteArray, length: Int) = throw IllegalStateException("boom")
        })
        feed(d, Packets.udp("10.9.0.1", "10.1.0.5", 4000, 53))
        assertEquals(1, wg.sent.size)
    }

    @Test fun withoutAnObserverTheOwnerIsNotLookedUpUnlessAppRulesNeedIt() {
        var lookups = 0
        val policy = (RoutePolicy.create(listOf(DestinationRule(IpPrefix.parse("10.1.0.0/16")!!, "wg")), emptyList(), setOf("wg")) as RoutePolicyResult.Ready).policy
        val d = Dispatcher(mapOf("wg" to wg), out, policy, { lookups++; 1 }, { _, _ -> }, pollMillis = 10).also { dispatcher = it; it.start() }
        feed(d, Packets.udp("10.9.0.1", "10.1.0.5", 4000, 53))
        assertEquals(0, lookups)
    }
}
