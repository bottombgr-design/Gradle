package org.netplatform.core.engineapi

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netplatform.core.tun.PacketInfo

class EnginePumpTest {
    private class FakePort : IpPacketPort {
        val sent = mutableListOf<ByteArray>()
        var acceptSends = true
        /** What receive() returns next: a code, plus the packet bytes when the code is a length. */
        val incoming = LinkedBlockingQueue<Pair<Int, ByteArray?>>()

        override fun send(packet: ByteArray, length: Int): Boolean {
            if (!acceptSends) return false
            sent += packet.copyOf(length)
            return true
        }

        override fun receive(buffer: ByteArray, timeoutMillis: Long): Int {
            val (code, bytes) = incoming.poll(timeoutMillis, TimeUnit.MILLISECONDS) ?: return 0
            bytes?.copyInto(buffer)
            return code
        }

        fun deliver(packet: ByteArray) = incoming.put(packet.size to packet)
        fun code(code: Int) = incoming.put(code to null)
    }

    private fun ipv4(payload: Int = 4): ByteArray {
        val p = ByteArray(20 + payload)
        p[0] = 0x45
        p[2] = (p.size shr 8).toByte()
        p[3] = p.size.toByte()
        p[8] = 64
        p[9] = 17
        intArrayOf(10, 9, 0, 2).forEachIndexed { i, v -> p[12 + i] = v.toByte() }
        intArrayOf(10, 9, 0, 1).forEachIndexed { i, v -> p[16 + i] = v.toByte() }
        return p
    }

    private val info = PacketInfo(4, 17, java.net.InetAddress.getByName("10.9.0.1"), java.net.InetAddress.getByName("10.9.0.2"), 24)
    private val out = ByteArrayOutputStream()
    private val failures = LinkedBlockingQueue<Throwable>()
    private fun pump(port: FakePort, output: OutputStream = out) =
        EnginePump(port, output, { failures.put(it) }, pollMillis = 20)

    private fun awaitUntil(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(5)
        assertTrue("timed out waiting for $what", cond())
    }

    @Test
    fun uplinkHandsPacketsToTheEngineAndCountsThem() {
        val port = FakePort()
        val p = pump(port)
        val pkt = ipv4()
        p.uplink.onPacket(info, pkt, pkt.size)
        assertEquals(1, port.sent.size)
        assertArrayEquals(pkt, port.sent[0])
        assertEquals(PumpCounters(1, 0, 0, 0), p.counters())
    }

    @Test
    fun uplinkDropsAndCountsWhenTheEngineRefuses() {
        val port = FakePort().apply { acceptSends = false }
        val p = pump(port)
        val pkt = ipv4()
        repeat(3) { p.uplink.onPacket(info, pkt, pkt.size) }
        assertTrue(port.sent.isEmpty())
        assertEquals(3, p.counters().uplinkDropped)
    }

    @Test
    fun nothingIsSentAfterStop() {
        val port = FakePort()
        val p = pump(port)
        p.start()
        assertTrue(p.stop())
        val pkt = ipv4()
        p.uplink.onPacket(info, pkt, pkt.size)
        assertTrue(port.sent.isEmpty())
        assertEquals(1, p.counters().uplinkDropped)
    }

    @Test
    fun downlinkWritesValidPacketsToTheTunnel() {
        val port = FakePort()
        val p = pump(port)
        p.start()
        val pkt = ipv4(8)
        port.deliver(pkt)
        awaitUntil("downlink write") { p.counters().downlinkPackets == 1L }
        assertArrayEquals(pkt, out.toByteArray())
        assertTrue(p.stop())
        assertTrue(failures.isEmpty())
    }

    @Test
    fun downlinkRefusesMalformedPacketsWithoutWritingThem() {
        val port = FakePort()
        val p = pump(port)
        p.start()
        port.deliver(byteArrayOf(0x45, 0, 0, 99)) // truncated header
        port.deliver(ByteArray(30) { 0x10 }) // unknown IP version
        val good = ipv4()
        port.deliver(good)
        awaitUntil("good packet") { p.counters().downlinkPackets == 1L }
        assertEquals(2, p.counters().downlinkDropped)
        assertArrayEquals(good, out.toByteArray())
        p.stop()
    }

    @Test
    fun anEngineThatClosesFailsTheTunnelExactlyOnce() {
        val port = FakePort()
        val p = pump(port)
        p.start()
        port.code(-1)
        assertTrue(failures.poll(5, TimeUnit.SECONDS) is IOException)
        Thread.sleep(100)
        assertTrue(failures.isEmpty())
        p.stop()
    }

    @Test
    fun anUnwritableTunnelFailsTheTunnel() {
        val port = FakePort()
        val broken = object : OutputStream() {
            override fun write(b: Int) = throw IOException("closed")
            override fun write(b: ByteArray, off: Int, len: Int) = throw IOException("closed")
        }
        val p = pump(port, broken)
        p.start()
        port.deliver(ipv4())
        assertTrue(failures.poll(5, TimeUnit.SECONDS) is IOException)
        p.stop()
    }

    @Test
    fun stopEndsTheThreadWithoutReportingAFailure() {
        val port = FakePort()
        val p = pump(port)
        p.start()
        assertTrue(p.stop())
        assertTrue(p.stop())
        port.code(-1) // too late to matter
        Thread.sleep(100)
        assertTrue(failures.isEmpty())
        assertFalse(Thread.getAllStackTraces().keys.any { it.name == EnginePump.THREAD_NAME && it.isAlive })
    }

    @Test
    fun anOversizedOrUnknownReceiveCodeIsDroppedNotWritten() {
        val port = FakePort()
        val p = EnginePump(port, out, { failures.put(it) }, bufferSize = 64, pollMillis = 20)
        p.start()
        port.code(-2)
        port.code(9999)
        val good = ipv4()
        port.deliver(good)
        awaitUntil("good packet") { p.counters().downlinkPackets == 1L }
        assertEquals(2, p.counters().downlinkDropped)
        p.stop()
    }

    @Test
    fun startTwiceIsRefused() {
        val p = pump(FakePort())
        p.start()
        val second = AtomicInteger()
        try { p.start() } catch (_: IllegalStateException) { second.incrementAndGet() }
        assertEquals(1, second.get())
        p.stop()
    }

    @Test
    fun uplinkFromManyThreadsIsCountedExactly() {
        val port = FakePort()
        val p = pump(port)
        val go = CountDownLatch(1)
        val pkt = ipv4()
        val threads = (1..4).map { Thread { go.await(); repeat(250) { synchronized(port) { p.uplink.onPacket(info, pkt, pkt.size) } } }.apply { start() } }
        go.countDown()
        threads.forEach { it.join() }
        assertEquals(1000, p.counters().uplinkPackets)
    }
}
