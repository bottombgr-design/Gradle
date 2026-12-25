package org.netplatform.core.monitoring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netplatform.core.engineapi.dispatch.PacketOutcome

class FlowMonitorTest {
    private var now = 1_000L
    private val store = InMemoryRecordStore()
    private val monitor = FlowMonitor(store, { now }, idleMillis = 30_000).also { it.setEnabled(true) }
    private val buf = ByteArray(64)

    private fun packet(key: org.netplatform.core.engineapi.dispatch.FlowKey, up: Boolean, n: Int, outcome: PacketOutcome = PacketOutcome.FORWARDED) =
        monitor.onPacket(key, up, outcome, buf, n)

    @Test fun countsBytesAndRecordsAFinishedFlowWithAConfirmedApp() {
        val k = Fx.key()
        monitor.onFlowDecided(k, 10123, "wireguard", byApp = true)
        packet(k, true, 100); packet(k, false, 1400); packet(k, true, 60)
        assertEquals(1, monitor.liveFlows().size)
        now += 31_000
        monitor.sweep()
        val r = store.flows(10).single()
        assertEquals(160L, r.bytesUp); assertEquals(1400L, r.bytesDown)
        assertEquals(2L, r.packetsUp); assertEquals(1L, r.packetsDown)
        assertEquals(10123, r.uid); assertEquals(Attribution.CONFIRMED, r.attribution)
        assertEquals("wireguard", r.engineId); assertEquals(RuleKind.APP, r.rule); assertEquals(FlowResult.FORWARDED, r.result)
        assertEquals(0, monitor.liveFlows().size)
    }

    @Test fun anUnknownOwnerIsNeverLabelledAsAnApp() {
        val k = Fx.key()
        monitor.onFlowDecided(k, null, "xray", byApp = false)
        packet(k, true, 80)
        val live = monitor.liveFlows().single()
        assertNull(live.uid); assertEquals(Attribution.UNKNOWN, live.attribution)
    }

    @Test fun refusedFlowsAreRecordedWithTheirReason() {
        val noRoute = Fx.key(dst = "1.1.1.1")
        monitor.onFlowDecided(noRoute, 10001, null, false)
        packet(noRoute, true, 70, PacketOutcome.NO_ROUTE)
        val unknownOwner = Fx.key(dst = "2.2.2.2")
        packet(unknownOwner, true, 70, PacketOutcome.OWNER_UNKNOWN)
        val mixed = Fx.key(dst = "3.3.3.3")
        monitor.onFlowDecided(mixed, 10002, "wireguard", true)
        packet(mixed, true, 70); packet(mixed, true, 70, PacketOutcome.ENGINE_FAILED)
        monitor.flush()
        val byDest = store.flows(10).associateBy { it.destination }
        assertEquals(FlowResult.REFUSED_NO_ROUTE, byDest["1.1.1.1"]!!.result)
        assertEquals(RuleKind.NONE, byDest["1.1.1.1"]!!.rule)
        assertEquals(FlowResult.REFUSED_OWNER_UNKNOWN, byDest["2.2.2.2"]!!.result)
        assertEquals(Attribution.UNKNOWN, byDest["2.2.2.2"]!!.attribution)
        assertEquals(FlowResult.PARTIAL, byDest["3.3.3.3"]!!.result)
    }

    @Test fun disabledMonitorRecordsNothingAndDisablingReleasesEverything() {
        val k = Fx.key()
        monitor.onFlowDecided(k, 1, "e", false); packet(k, true, 50)
        monitor.setEnabled(false)
        assertEquals(0, monitor.liveFlows().size)
        packet(k, true, 50); monitor.flush()
        assertEquals(0, store.flowCount())
        assertEquals(false, monitor.stats().enabled)
    }

    @Test fun theActiveTableIsBoundedAndEvictedFlowsAreKept() {
        monitor.setLevel(MonitorLevel.REDUCED)
        repeat(200) { packet(Fx.key(sport = 1000 + it), true, 60) }
        assertEquals(128, monitor.stats().activeFlows)
        assertEquals(72L, monitor.stats().flowsEvicted)
        assertEquals(72, store.flowCount())
    }

    @Test fun reducedLevelStopsReadingDns() {
        val q = Fx.udp("10.0.0.2", "9.9.9.9", 5000, 53, Fx.dnsQuery("example.org"))
        val k = Fx.key("9.9.9.9", 53, 17, 5000)
        monitor.setLevel(MonitorLevel.REDUCED)
        monitor.onFlowDecided(k, 5, "e", false); monitor.onPacket(k, true, PacketOutcome.FORWARDED, q, q.size)
        assertEquals(0, store.dnsCount())
        monitor.setLevel(MonitorLevel.NORMAL)
        monitor.onPacket(k, true, PacketOutcome.FORWARDED, q, q.size)
        assertEquals(1, store.dnsCount())
    }

    @Test fun dnsQueriesAreRecordedAndAnswersNameLaterFlows() {
        val dns = Fx.key("9.9.9.9", 53, 17, 5000)
        monitor.onFlowDecided(dns, 10123, "wireguard", true)
        val q = Fx.udp("10.0.0.2", "9.9.9.9", 5000, 53, Fx.dnsQuery("example.org"))
        monitor.onPacket(dns, true, PacketOutcome.FORWARDED, q, q.size)
        val a = Fx.udp("9.9.9.9", "10.0.0.2", 53, 5000, Fx.dnsResponse("example.org", byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34)))
        monitor.onPacket(dns, false, PacketOutcome.FORWARDED, a, a.size)
        val rec = store.dns(5).single()
        assertEquals("example.org", rec.name); assertEquals(10123, rec.uid); assertEquals(1, rec.queryType)

        val web = Fx.key()
        monitor.onFlowDecided(web, 10123, "wireguard", true)
        packet(web, true, 90)
        assertEquals("example.org", monitor.liveFlows().first { it.destinationPort == 443 }.hostname)
        val other = Fx.key(dst = "203.0.113.9")
        monitor.onFlowDecided(other, 10123, "wireguard", true); packet(other, true, 90)
        assertNull(monitor.liveFlows().first { it.destination == "203.0.113.9" }.hostname)
    }

    @Test fun aGarbageDnsPayloadIsIgnored() {
        val k = Fx.key("9.9.9.9", 53, 17, 5000)
        monitor.onFlowDecided(k, 1, "e", false)
        val junk = Fx.udp("10.0.0.2", "9.9.9.9", 5000, 53, ByteArray(40) { 0xFF.toByte() })
        monitor.onPacket(k, true, PacketOutcome.FORWARDED, junk, junk.size)
        assertEquals(0, store.dnsCount())
        assertEquals(1, monitor.liveFlows().size)
    }

    @Test fun recordsHoldNoSourceAddressOrPayloadFields() {
        val names = FlowRecord::class.java.declaredFields.map { it.name }
        assertTrue(names.none { it.contains("source", true) || it.contains("payload", true) || it.contains("content", true) })
    }

    @Test fun anAppNotFoundAtTheFirstPacketIsLookedUpAgainButOnlyAFewTimes() {
        var calls = 0
        var answer: Int? = null
        val m = FlowMonitor(store, { now }, owners = { calls++; answer }).also { it.setEnabled(true) }
        val k = Fx.key()
        m.onFlowDecided(k, null, "wireguard", false)
        m.onPacket(k, true, PacketOutcome.FORWARDED, buf, 60) // first packet: lookup 1, nothing
        m.onPacket(k, true, PacketOutcome.FORWARDED, buf, 60) // too soon: no lookup
        assertEquals(1, calls)
        now += 300; answer = 10077
        m.onPacket(k, true, PacketOutcome.FORWARDED, buf, 60)
        val live = m.liveFlows().single()
        assertEquals(10077, live.uid); assertEquals(Attribution.CONFIRMED, live.attribution)
        assertEquals(2, calls)
        now += 300
        m.onPacket(k, true, PacketOutcome.FORWARDED, buf, 60) // known now: no more lookups
        assertEquals(2, calls)

        val never = FlowMonitor(InMemoryRecordStore(), { now }, owners = { calls++; null }).also { it.setEnabled(true) }
        val before = calls
        repeat(10) { now += 300; never.onPacket(Fx.key(dst = "8.8.8.8"), true, PacketOutcome.FORWARDED, buf, 60) }
        assertEquals(3, calls - before) // gives up after MAX_OWNER_RETRIES
    }
}
