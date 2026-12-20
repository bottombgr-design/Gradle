package org.netplatform.core.engineapi.dispatch

import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.netplatform.core.engineapi.IpPacketPort
import org.netplatform.core.tun.PacketInfo
import org.netplatform.core.tun.PacketParser
import org.netplatform.core.tun.ParseResult

internal object Packets {
    private fun ip(text: String) = text.split('.').map { it.toInt().toByte() }.toByteArray()

    /** IPv4 with a TCP, UDP or other payload. The IP checksum is not needed by the parser. */
    fun v4(src: String, dst: String, protocol: Int, srcPort: Int, dstPort: Int, payloadSize: Int = 4, flagsAndOffset: Int = 0): ByteArray {
        val l4 = if (protocol == 6 || protocol == 17) 4 + payloadSize else payloadSize
        val p = ByteArray(20 + l4)
        p[0] = 0x45
        p[2] = (p.size shr 8).toByte(); p[3] = p.size.toByte()
        p[6] = (flagsAndOffset shr 8).toByte(); p[7] = flagsAndOffset.toByte()
        p[8] = 64; p[9] = protocol.toByte()
        ip(src).copyInto(p, 12); ip(dst).copyInto(p, 16)
        if (protocol == 6 || protocol == 17) {
            p[20] = (srcPort shr 8).toByte(); p[21] = srcPort.toByte()
            p[22] = (dstPort shr 8).toByte(); p[23] = dstPort.toByte()
        }
        return p
    }

    fun udp(src: String, dst: String, srcPort: Int, dstPort: Int) = v4(src, dst, 17, srcPort, dstPort)

    fun v6(src: ByteArray, dst: ByteArray, nextHeader: Int, srcPort: Int, dstPort: Int): ByteArray {
        val p = ByteArray(40 + 8)
        p[0] = 0x60
        p[4] = 0; p[5] = 8
        p[6] = nextHeader.toByte(); p[7] = 64
        src.copyInto(p, 8); dst.copyInto(p, 24)
        p[40] = (srcPort shr 8).toByte(); p[41] = srcPort.toByte()
        p[42] = (dstPort shr 8).toByte(); p[43] = dstPort.toByte()
        return p
    }

    fun info(packet: ByteArray): PacketInfo = (PacketParser.parse(packet, packet.size) as ParseResult.Valid).info
}

/** A fake engine: records what it is sent, and returns what the test queues for it. */
internal class FakePort(private val capacity: Int = Int.MAX_VALUE) : IpPacketPort {
    val sent = java.util.Collections.synchronizedList(mutableListOf<ByteArray>())
    private val incoming = LinkedBlockingQueue<Pair<Int, ByteArray?>>()

    override fun send(packet: ByteArray, length: Int): Boolean {
        if (sent.size >= capacity) return false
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

/** Records each write to the tunnel as one packet. */
internal class TunnelOutput : OutputStream() {
    val packets = java.util.Collections.synchronizedList(mutableListOf<ByteArray>())
    override fun write(b: Int) = throw UnsupportedOperationException()
    override fun write(b: ByteArray, off: Int, len: Int) { packets += b.copyOfRange(off, off + len) }
}

internal fun awaitUntil(what: String, timeoutMillis: Long = 5_000, cond: () -> Boolean) {
    val end = System.currentTimeMillis() + timeoutMillis
    while (!cond() && System.currentTimeMillis() < end) Thread.sleep(5)
    org.junit.Assert.assertTrue("timed out waiting for $what", cond())
}
