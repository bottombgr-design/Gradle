package org.netplatform.engines.local

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UdpLocalForwarderTest {
    private val app = InetAddress.getByName("10.0.0.2")
    private val loop = InetAddress.getByName("127.0.0.1")
    private lateinit var echo: DatagramSocket
    private val forwarders = mutableListOf<UdpLocalForwarder>()

    @Before fun startEcho() {
        echo = DatagramSocket(0, loop)
        thread(isDaemon = true) {
            val buf = ByteArray(4096)
            while (!echo.isClosed) {
                val p = DatagramPacket(buf, buf.size)
                try { echo.receive(p) } catch (_: java.io.IOException) { return@thread }
                try { echo.send(DatagramPacket(buf, p.length, p.socketAddress)) } catch (_: java.io.IOException) { return@thread }
            }
        }
    }

    @After fun stop() { echo.close(); forwarders.forEach { it.close() } }

    private fun forwarder(mtu: Int = 1500, protect: (DatagramSocket) -> Boolean = { true }, maxFlows: Int = 256, idle: Long = 60_000, loopbackOk: Boolean = true) =
        UdpLocalForwarder(mtu, protect, maxFlows, idle, allowLoopback = loopbackOk).also { forwarders += it }

    private fun packet(payload: ByteArray, srcPort: Int = 5000, dst: InetAddress = loop, dstPort: Int = echo.localPort) =
        UdpPacketCodec.build(app, srcPort, dst, dstPort, payload, payload.size)

    private fun receive(f: UdpLocalForwarder, wait: Long = 3_000): ByteArray? {
        val buf = ByteArray(2000)
        val n = f.receive(buf, wait)
        return if (n > 0) buf.copyOf(n) else null
    }

    @Test fun relaysADatagramAndReturnsTheReplyAsAnIpPacket() {
        val f = forwarder()
        val out = packet("hello".toByteArray())
        assertTrue(f.send(out, out.size))
        val reply = receive(f)!!
        val d = UdpPacketCodec.parse(reply, reply.size)!!
        assertEquals(loop, d.source); assertEquals(echo.localPort, d.sourcePort)
        assertEquals(app, d.destination); assertEquals(5000, d.destinationPort)
        assertEquals("hello", String(reply, d.offset, d.length))
        assertEquals(1, f.stats().activeFlows)
        assertEquals(1L, f.stats().uplinkDatagrams); assertEquals(1L, f.stats().downlinkDatagrams)
    }

    @Test fun separateAppSocketsGetSeparateFlowsAndOnlyTheirOwnReplies() {
        val f = forwarder()
        for ((port, text) in listOf(5001 to "one", 5002 to "two")) { val p = packet(text.toByteArray(), srcPort = port); assertTrue(f.send(p, p.size)) }
        val got = (1..2).associate { val r = receive(f)!!; val d = UdpPacketCodec.parse(r, r.size)!!; d.destinationPort to String(r, d.offset, d.length) }
        assertEquals(mapOf(5001 to "one", 5002 to "two"), got)
        assertEquals(2, f.stats().activeFlows)
    }

    @Test fun repliesAreWellFormedWithValidChecksums() {
        val f = forwarder()
        val out = packet(ByteArray(33) { it.toByte() }); f.send(out, out.size)
        val r = receive(f)!!
        assertEquals(0, UdpPacketCodec.checksum(r, 0, 20, 0)) // IPv4 header sums to zero with its checksum in place
        var pseudo = 0L
        for (i in 12 until 20 step 2) pseudo += ((r[i].toInt() and 0xFF) shl 8) or (r[i + 1].toInt() and 0xFF)
        pseudo += 17 + (r.size - 20)
        assertEquals(0, UdpPacketCodec.checksum(r, 20, r.size - 20, pseudo))
        val d = UdpPacketCodec.parse(r, r.size)!!
        assertArrayEquals(ByteArray(33) { it.toByte() }, r.copyOfRange(d.offset, d.offset + d.length))
    }

    @Test fun ipv6PacketsRoundTripThroughTheCodecWithAValidChecksum() {
        val src = InetAddress.getByName("2001:db8::1"); val dst = InetAddress.getByName("2001:db8::2")
        val p = UdpPacketCodec.build(src, 1234, dst, 53, "abc".toByteArray(), 3)
        val d = UdpPacketCodec.parse(p, p.size)!!
        assertEquals(src, d.source); assertEquals(53, d.destinationPort); assertEquals(3, d.length)
        var pseudo = 0L
        for (i in 8 until 40 step 2) pseudo += ((p[i].toInt() and 0xFF) shl 8) or (p[i + 1].toInt() and 0xFF)
        pseudo += 17 + 11
        assertEquals(0, UdpPacketCodec.checksum(p, 40, 11, pseudo))
    }

    @Test fun aSocketThatCannotBeProtectedMeansNoTrafficIsSent() {
        val f = forwarder(protect = { false })
        val p = packet("x".toByteArray())
        assertFalse(f.send(p, p.size))
        assertEquals(1L, f.stats().protectFailed); assertEquals(0, f.stats().activeFlows)
        assertEquals(null, receive(f, 300))
    }

    @Test fun everySocketIsProtectedBeforeUse() {
        val seen = java.util.Collections.synchronizedList(mutableListOf<Boolean>())
        val f = forwarder(protect = { s -> seen += s.isConnected; true })
        val p = packet("x".toByteArray()); f.send(p, p.size)
        assertEquals(listOf(false), seen) // protected while still unconnected, before any packet left
    }

    @Test fun nonUdpAndOddPacketsAreDroppedAndCounted() {
        val f = forwarder()
        val tcp = packet("x".toByteArray()).also { it[9] = 6 }
        assertFalse(f.send(tcp, tcp.size))
        val fragment = packet("x".toByteArray()).also { it[6] = 0x20 }
        assertFalse(f.send(fragment, fragment.size))
        assertFalse(f.send(ByteArray(10), 10))
        assertEquals(3L, f.stats().unsupported); assertEquals(0, f.stats().activeFlows)
    }

    @Test fun dangerousDestinationsAreNeverContacted() {
        val f = forwarder(loopbackOk = false)
        for (dst in listOf("127.0.0.1", "224.0.0.251", "255.255.255.255", "0.0.0.0", "::1")) {
            val p = UdpPacketCodec.build(app, 5000, InetAddress.getByName(dst).let { if (it.address.size == 16) app else it }, 9, "x".toByteArray(), 1)
            if (dst != "::1") assertFalse(dst, f.send(p, p.size))
        }
        val zeroPort = UdpPacketCodec.build(app, 5000, InetAddress.getByName("192.0.2.1"), 0, "x".toByteArray(), 1)
        assertFalse(f.send(zeroPort, zeroPort.size))
        assertEquals(5L, f.stats().blockedDestinations)
    }

    @Test fun theNumberOfFlowsIsBounded() {
        val f = forwarder(maxFlows = 2)
        val results = (1..4).map { val p = packet("x".toByteArray(), srcPort = 6000 + it); f.send(p, p.size) }
        assertEquals(listOf(true, true, false, false), results)
        assertEquals(2L, f.stats().flowLimitRefused)
    }

    @Test fun aReplyLargerThanTheTunnelMtuIsDroppedNotFragmented() {
        val f = forwarder(mtu = 100)
        val p = packet(ByteArray(200)); f.send(p, p.size)
        assertEquals(null, receive(f, 500))
        assertEquals(1L, f.stats().downlinkDropped)
    }

    @Test fun idleFlowsAreClosed() {
        val f = forwarder(idle = 50)
        val p = packet("x".toByteArray()); f.send(p, p.size); receive(f)
        val end = System.currentTimeMillis() + 5_000
        while (f.stats().activeFlows > 0 && System.currentTimeMillis() < end) Thread.sleep(50)
        assertEquals(0, f.stats().activeFlows)
    }

    @Test fun closingStopsEverything() {
        val f = forwarder()
        val p = packet("x".toByteArray()); f.send(p, p.size)
        f.close()
        assertEquals(-1, f.receive(ByteArray(10), 100))
        assertFalse(f.send(p, p.size))
        assertEquals(0, f.stats().activeFlows)
    }
}
