package org.netplatform.core.engineapi.dispatch

import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netplatform.core.common.IpPrefix

class DispatcherTest {
    private val wg = FakePort()
    private val xr = FakePort()
    private val out = TunnelOutput()
    private val failures = LinkedBlockingQueue<Pair<String, Throwable>>()
    private var dispatcher: Dispatcher? = null

    private fun rule(prefix: String, engine: String) = DestinationRule(IpPrefix.parse(prefix)!!, engine)

    private fun build(
        destinations: List<DestinationRule> = listOf(rule("10.1.0.0/16", "wg"), rule("10.2.0.0/16", "xr")),
        apps: List<AppRule> = emptyList(),
        owners: FlowOwnerResolver = FlowOwnerResolver { null },
        ports: Map<String, org.netplatform.core.engineapi.IpPacketPort> = mapOf("wg" to wg, "xr" to xr),
        output: OutputStream = out,
        maxFlows: Int = 100,
        clock: () -> Long = System::currentTimeMillis,
    ): Dispatcher {
        val policy = (RoutePolicy.create(destinations, apps, ports.keys) as RoutePolicyResult.Ready).policy
        return Dispatcher(ports, output, policy, owners, { id, e -> failures.put(id to e) }, maxFlows = maxFlows, clock = clock, pollMillis = 10)
            .also { dispatcher = it; it.start() }
    }

    @After
    fun tearDown() {
        dispatcher?.stop()
    }

    private fun feed(d: Dispatcher, packet: ByteArray) = d.uplink.onPacket(Packets.info(packet), packet, packet.size)

    @Test
    fun twoEnginesWorkAtTheSameTimeAndEachGetsOnlyItsOwnTraffic() {
        val d = build()
        val toWg = Packets.udp("10.9.0.1", "10.1.0.5", 4000, 53)
        val toXr = Packets.udp("10.9.0.1", "10.2.0.5", 4001, 53)
        repeat(3) { feed(d, toWg); feed(d, toXr) }
        assertEquals(3, wg.sent.size)
        assertEquals(3, xr.sent.size)
        assertTrue(wg.sent.all { it.contentEquals(toWg) })
        assertTrue(xr.sent.all { it.contentEquals(toXr) })

        val replyWg = Packets.udp("10.1.0.5", "10.9.0.1", 53, 4000)
        val replyXr = Packets.udp("10.2.0.5", "10.9.0.1", 53, 4001)
        wg.deliver(replyWg); xr.deliver(replyXr)
        awaitUntil("both answers") { out.packets.size == 2 }
        assertTrue(out.packets.any { it.contentEquals(replyWg) })
        assertTrue(out.packets.any { it.contentEquals(replyXr) })
        val c = d.counters()
        assertEquals(3L, c.lanes.getValue("wg").uplinkPackets)
        assertEquals(1L, c.lanes.getValue("wg").downlinkPackets)
        assertEquals(1L, c.lanes.getValue("xr").downlinkPackets)
        assertEquals(2, c.flows)
    }

    @Test
    fun trafficWithNoRuleIsRefusedAndGoesNowhere() {
        val d = build()
        feed(d, Packets.udp("10.9.0.1", "192.0.2.7", 4000, 53))
        assertTrue(wg.sent.isEmpty() && xr.sent.isEmpty())
        assertEquals(1L, d.counters().noRoute)
        assertEquals(0, d.counters().flows)
    }

    @Test
    fun anAnswerFromTheWrongEngineIsNotWrittenToTheTunnel() {
        val d = build()
        feed(d, Packets.udp("10.9.0.1", "10.1.0.5", 4000, 53)) // flow belongs to wg
        xr.deliver(Packets.udp("10.1.0.5", "10.9.0.1", 53, 4000)) // xr claims to answer it
        awaitUntil("the claim is counted") { d.counters().lanes.getValue("xr").downlinkUnmapped == 1L }
        assertTrue(out.packets.isEmpty())
        // The right engine can still answer.
        wg.deliver(Packets.udp("10.1.0.5", "10.9.0.1", 53, 4000))
        awaitUntil("the real answer") { out.packets.size == 1 }
    }

    @Test
    fun anAnswerNobodyAskedForIsDropped() {
        val d = build()
        wg.deliver(Packets.udp("10.1.0.5", "10.9.0.1", 53, 4000))
        awaitUntil("counted") { d.counters().lanes.getValue("wg").downlinkUnmapped == 1L }
        assertTrue(out.packets.isEmpty())
    }

    @Test
    fun aFailedEngineStopsOnlyItsOwnLaneAndNothingIsSentAround() {
        val d = build()
        feed(d, Packets.udp("10.9.0.1", "10.1.0.5", 4000, 53))
        feed(d, Packets.udp("10.9.0.1", "10.2.0.5", 4001, 53))
        wg.code(-1) // the WireGuard engine closes
        val (id, _) = failures.poll(5, java.util.concurrent.TimeUnit.SECONDS)!!
        assertEquals("wg", id)
        assertTrue(d.laneFailed("wg"))
        assertFalse(d.laneFailed("xr"))

        val before = xr.sent.size
        feed(d, Packets.udp("10.9.0.1", "10.1.0.5", 4000, 53)) // existing wg flow
        feed(d, Packets.udp("10.9.0.1", "10.1.0.6", 4002, 53)) // new wg flow
        assertEquals("nothing for wg reached xr", before, xr.sent.size)
        assertEquals(1, wg.sent.size) // only the packet from before the failure
        assertEquals(2L, d.counters().lanes.getValue("wg").uplinkRefusedEngineFailed)

        // xr keeps working both ways.
        feed(d, Packets.udp("10.9.0.1", "10.2.0.5", 4001, 53))
        assertEquals(before + 1, xr.sent.size)
        xr.deliver(Packets.udp("10.2.0.5", "10.9.0.1", 53, 4001))
        awaitUntil("xr answer") { out.packets.size == 1 }
        assertTrue(failures.isEmpty())
    }

    @Test
    fun anAppRuleForAFailedEngineDoesNotFallBackToADestinationRule() {
        val owners = FlowOwnerResolver { if (it.sourcePort == 5000) 10123 else 10124 }
        val d = build(
            destinations = listOf(rule("10.1.0.0/16", "wg"), rule("10.2.0.0/16", "xr")),
            apps = listOf(AppRule(10123, "wg")),
            owners = owners,
        )
        xr.deliver(Packets.udp("10.2.0.9", "10.9.0.1", 1, 1)) // make no difference
        wg.code(-1)
        failures.poll(5, java.util.concurrent.TimeUnit.SECONDS)!!
        // App 10123 is bound to wg, even for a destination that xr serves.
        feed(d, Packets.udp("10.9.0.1", "10.2.0.5", 5000, 53))
        assertTrue("no fallback to xr", xr.sent.isEmpty())
        assertEquals(1L, d.counters().lanes.getValue("wg").uplinkRefusedEngineFailed)
        // Another app still uses the destination rule.
        feed(d, Packets.udp("10.9.0.1", "10.2.0.5", 5001, 53))
        assertEquals(1, xr.sent.size)
    }

    @Test
    fun separateAppsUseSeparateEngines() {
        val owners = FlowOwnerResolver { key -> when (key.sourcePort) { 6000 -> 10001; 6001 -> 10002; else -> 10003 } }
        val d = build(
            destinations = emptyList(),
            apps = listOf(AppRule(10001, "wg"), AppRule(10002, "xr")),
            owners = owners,
        )
        feed(d, Packets.udp("10.9.0.1", "203.0.113.9", 6000, 443))
        feed(d, Packets.udp("10.9.0.1", "203.0.113.9", 6001, 443)) // same destination, other app
        feed(d, Packets.udp("10.9.0.1", "203.0.113.9", 6002, 443)) // unknown app, no rule
        assertEquals(1, wg.sent.size)
        assertEquals(1, xr.sent.size)
        assertEquals(1L, d.counters().noRoute)
        wg.deliver(Packets.udp("203.0.113.9", "10.9.0.1", 443, 6000))
        awaitUntil("answer to the first app") { out.packets.size == 1 }
    }

    @Test
    fun anUnknownAppIsRefusedNotGivenToTheDestinationEngineAndNotRemembered() {
        var known = false
        val d = build(
            apps = listOf(AppRule(10001, "xr")),
            owners = FlowOwnerResolver { if (known) 10001 else null },
        )
        // The destination rule says wg, but the app rule says xr, and the app is not known yet.
        repeat(3) { feed(d, Packets.udp("10.9.0.1", "10.1.0.5", 6000, 53)) }
        assertTrue(wg.sent.isEmpty() && xr.sent.isEmpty())
        assertEquals(3L, d.counters().ownerUnknown)
        assertEquals(0, d.counters().flows)
        // Once the app can be found, the same flow goes to the app's engine.
        known = true
        feed(d, Packets.udp("10.9.0.1", "10.1.0.5", 6000, 53))
        assertEquals(1, xr.sent.size)
        assertTrue(wg.sent.isEmpty())
    }

    @Test
    fun protocolsWithoutPortsUseTheDestinationRuleWhenTheOwnerIsUnknown() {
        val d = build(apps = listOf(AppRule(10001, "xr")), owners = FlowOwnerResolver { null })
        feed(d, Packets.v4("10.9.0.1", "10.1.0.5", 1, 0, 0, payloadSize = 8)) // ICMP
        assertEquals(1, wg.sent.size)
        assertEquals(0L, d.counters().ownerUnknown)
    }

    @Test
    fun theOwnerIsLookedUpOnceForTheFirstPacketOfAFlow() {
        val lookups = AtomicInteger()
        val d = build(
            destinations = emptyList(),
            apps = listOf(AppRule(1, "wg")),
            owners = FlowOwnerResolver { lookups.incrementAndGet(); 1 },
        )
        repeat(5) { feed(d, Packets.udp("10.9.0.1", "203.0.113.9", 6000, 443)) }
        assertEquals(1, lookups.get())
        assertEquals(5, wg.sent.size)
    }

    @Test
    fun ownersAreNotLookedUpWhenNoAppRuleExists() {
        val lookups = AtomicInteger()
        val d = build(owners = FlowOwnerResolver { lookups.incrementAndGet(); 1 })
        feed(d, Packets.udp("10.9.0.1", "10.1.0.5", 4000, 53))
        assertEquals(0, lookups.get())
    }

    @Test
    fun anEngineThatRefusesPacketsHasThemCountedAndNothingQueuesUp() {
        val small = FakePort(capacity = 2)
        val d = build(destinations = listOf(rule("10.1.0.0/16", "wg")), ports = mapOf("wg" to small))
        repeat(10) { feed(d, Packets.udp("10.9.0.1", "10.1.0.5", 4000, 53)) }
        assertEquals(2, small.sent.size)
        val c = d.counters().lanes.getValue("wg")
        assertEquals(2L, c.uplinkPackets)
        assertEquals(8L, c.uplinkRefusedByEngine)
    }

    @Test
    fun theFlowTableStaysWithinItsLimit() {
        val d = build(maxFlows = 5)
        repeat(50) { feed(d, Packets.udp("10.9.0.1", "10.1.0.5", 7000 + it, 53)) }
        val c = d.counters()
        assertEquals(5, c.flows)
        assertEquals(45L, c.flowEvictions)
        assertEquals(50, wg.sent.size)
    }

    @Test
    fun anIdleFlowIsForgottenSoItsLateAnswerIsDropped() {
        var now = 0L
        val d = build(clock = { now })
        feed(d, Packets.udp("10.9.0.1", "10.1.0.5", 4000, 53))
        now = Dispatcher.DEFAULT_IDLE_MILLIS + 1
        wg.deliver(Packets.udp("10.1.0.5", "10.9.0.1", 53, 4000))
        awaitUntil("late answer counted") { d.counters().lanes.getValue("wg").downlinkUnmapped == 1L }
        assertTrue(out.packets.isEmpty())
    }

    @Test
    fun fragmentsAndBrokenPacketsAreCountedNotForwarded() {
        val d = build()
        val fragment = Packets.v4("10.9.0.1", "10.1.0.5", 17, 1, 2, flagsAndOffset = 0x2000)
        feed(d, fragment)
        val broken = Packets.v4("10.9.0.1", "10.1.0.5", 1, 0, 0, payloadSize = 2).also { it[9] = 17 }
        feed(d, broken)
        assertTrue(wg.sent.isEmpty())
        assertEquals(1L, d.counters().fragments)
        assertEquals(1L, d.counters().malformed)
    }

    @Test
    fun invalidOrOversizedEnginePacketsAreDroppedAndTheLaneKeepsRunning() {
        val d = build()
        feed(d, Packets.udp("10.9.0.1", "10.1.0.5", 4000, 53))
        wg.deliver(byteArrayOf(1, 2, 3)) // not an IP packet
        wg.code(1_000_000) // claims to be bigger than the buffer
        wg.deliver(Packets.udp("10.1.0.5", "10.9.0.1", 53, 4000))
        awaitUntil("good answer") { out.packets.size == 1 }
        assertEquals(2L, d.counters().lanes.getValue("wg").downlinkInvalid)
        assertFalse(d.laneFailed("wg"))
    }

    @Test
    fun aBrokenTunnelFailsTheLaneThatFoundIt() {
        val broken = object : OutputStream() {
            override fun write(b: Int) = throw IOException("closed")
            override fun write(b: ByteArray, off: Int, len: Int) = throw IOException("closed")
        }
        val d = build(output = broken)
        feed(d, Packets.udp("10.9.0.1", "10.1.0.5", 4000, 53))
        wg.deliver(Packets.udp("10.1.0.5", "10.9.0.1", 53, 4000))
        val (id, error) = failures.poll(5, java.util.concurrent.TimeUnit.SECONDS)!!
        assertEquals("wg", id)
        assertTrue(error is IOException)
    }

    @Test
    fun stopIsIdempotentSilentAndRefusesFurtherTraffic() {
        val d = build()
        assertTrue(d.stop())
        assertTrue(d.stop())
        feed(d, Packets.udp("10.9.0.1", "10.1.0.5", 4000, 53))
        assertTrue(wg.sent.isEmpty())
        wg.code(-1)
        Thread.sleep(50)
        assertTrue("no failure is reported after stop", failures.isEmpty())
    }

    @Test
    fun aDispatcherNeedsAnEngineAndStartsOnce() {
        val d = build()
        assertTrue(runCatching { d.start() }.isFailure)
        assertTrue(runCatching {
            Dispatcher(emptyMap(), out, (RoutePolicy.create(emptyList(), emptyList(), emptySet()) as RoutePolicyResult.Ready).policy, onLaneFailure = { _, _ -> })
        }.isFailure)
    }

    @Test
    fun uplinkPacketsAreCopiedByTheEngineNotKeptByTheDispatcher() {
        val d = build()
        val p = Packets.udp("10.9.0.1", "10.1.0.5", 4000, 53)
        val original = p.copyOf()
        feed(d, p)
        p.fill(0) // the tunnel reader reuses its buffer
        assertArrayEquals(original, wg.sent.single())
    }
}
