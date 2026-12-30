package org.netplatform.engines.local

import java.net.InetAddress
import java.net.ServerSocket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalForwarderTcpTest {
    private val app = InetAddress.getByName("198.18.0.2")
    private val lo = InetAddress.getByName("127.0.0.1")

    private fun forwarder(allowLoopback: Boolean = true) =
        LocalForwarder(1400, { true }, { true }, allowLoopback = allowLoopback)

    private fun next(f: LocalForwarder, timeout: Long = 5_000): TcpSegment? {
        val buf = ByteArray(2000)
        val end = System.currentTimeMillis() + timeout
        while (System.currentTimeMillis() < end) {
            val n = f.receive(buf, 200)
            if (n > 0) {
                val s = TcpPacketCodec.parse(buf, n) ?: continue
                lastPayload = buf.copyOfRange(s.payloadOffset, s.payloadOffset + s.payloadLength)
                return s
            }
        }
        return null
    }
    private var lastPayload = ByteArray(0)

    private fun pkt(port: Int, flags: Int, seq: Long, ack: Long, data: ByteArray = ByteArray(0), mss: Int? = null) =
        TcpPacketCodec.build(app, 41000, lo, port, seq, ack, flags, 65_535, data, 0, data.size, mss)

    @Test fun anAppConnectionIsRelayedToARealServerAndBack() {
        ServerSocket(0, 1, lo).use { server ->
            val echo = Thread {
                server.accept().use { s ->
                    val buf = ByteArray(100); val n = s.getInputStream().read(buf)
                    s.getOutputStream().write(buf, 0, n); s.getOutputStream().flush()
                }
            }.apply { isDaemon = true; start() }
            forwarder().use { f ->
                val p = server.localPort
                val syn = pkt(p, TcpFlags.SYN, 100, 0, mss = 1360)
                assertTrue(f.send(syn, syn.size))
                val sa = next(f)!!
                assertTrue(sa.syn && sa.ackFlag); assertEquals(101L, sa.ack)
                val ours = sa.seq + 1
                val ack = pkt(p, TcpFlags.ACK, 101, ours)
                f.send(ack, ack.size)
                val data = pkt(p, TcpFlags.ACK or TcpFlags.PSH, 101, ours, "ping".toByteArray())
                f.send(data, data.size)
                var got = ""
                val end = System.currentTimeMillis() + 5_000
                while (got.isEmpty() && System.currentTimeMillis() < end) {
                    val s = next(f, 1_000) ?: continue
                    if (s.payloadLength > 0) got = String(lastPayload)
                }
                assertEquals("ping", got)
                assertEquals(1L, f.tcpStats().opened)
                echo.join(2_000)
            }
        }
    }

    @Test fun aClosedPortIsAnsweredWithAReset() {
        val port = ServerSocket(0, 1, lo).use { it.localPort } // closed again at once
        forwarder().use { f ->
            val syn = pkt(port, TcpFlags.SYN, 100, 0, mss = 1360)
            f.send(syn, syn.size)
            val r = next(f)!!
            assertTrue(r.rst)
        }
    }

    @Test fun aSegmentForNoConnectionGetsAResetAndLoopbackIsNeverContactedByDefault() {
        forwarder().use { f ->
            val stray = pkt(9, TcpFlags.ACK, 5, 6)
            assertEquals(false, f.send(stray, stray.size))
            assertTrue(next(f)!!.rst)
        }
        forwarder(allowLoopback = false).use { f ->
            val syn = pkt(9, TcpFlags.SYN, 1, 0)
            f.send(syn, syn.size)
            assertTrue(next(f)!!.rst)
            assertEquals(1L, f.tcpStats().blockedDestinations)
            assertEquals(0L, f.tcpStats().opened)
        }
    }
}
