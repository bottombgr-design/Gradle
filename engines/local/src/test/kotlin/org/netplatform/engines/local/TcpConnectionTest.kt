package org.netplatform.engines.local

import java.io.ByteArrayOutputStream
import java.net.InetAddress
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TcpConnectionTest {
    private class FakeIo : RemoteIo {
        val written = ByteArrayOutputStream()
        val toRead = java.util.ArrayDeque<ByteArray>()
        var eof = false
        var writeLimit = Int.MAX_VALUE
        var failRead = false
        var shutdown = false
        var closed = false
        override fun write(data: ByteArray, offset: Int, length: Int): Int {
            val n = minOf(length, writeLimit); written.write(data, offset, n); return n
        }
        override fun read(into: ByteArray, offset: Int, length: Int): Int {
            if (failRead) throw java.io.IOException("boom")
            val head = toRead.peekFirst() ?: return if (eof) -1 else 0
            val n = minOf(length, head.size)
            head.copyInto(into, offset, 0, n)
            if (n == head.size) toRead.pollFirst() else { toRead.pollFirst(); toRead.addFirst(head.copyOfRange(n, head.size)) }
            return n
        }
        override fun shutdownOutput() { shutdown = true }
        override fun close() { closed = true }
    }

    private val appAddr = InetAddress.getByName("10.0.0.2")
    private val remoteAddr = InetAddress.getByName("192.0.2.9")
    private val out = mutableListOf<TcpSegment>()
    private val raw = mutableListOf<ByteArray>()
    private var now = 1_000L
    private val io = FakeIo()
    private var appSeqStart = 5_000L
    private var appSeq = 0L
    private var appAck = 0L
    private lateinit var conn: TcpConnection

    private fun emit(p: ByteArray): Boolean {
        raw += p
        out += TcpPacketCodec.parse(p, p.size)!!
        return true
    }

    private fun appSegment(flags: Int, payload: ByteArray = ByteArray(0), seq: Long = appSeq, ack: Long = appAck, window: Int = 65_535, mss: Int? = null): ByteArray =
        TcpPacketCodec.build(appAddr, 40000, remoteAddr, 443, seq, ack, flags, window, payload, 0, payload.size, mss)

    private fun deliver(p: ByteArray) {
        val seg = TcpPacketCodec.parse(p, p.size)!!
        conn.onSegment(seg, p)
    }

    private fun open(mtu: Int = 1500, synMss: Int? = 1460, isn: Long = 777, window: Int = 65_535): TcpConnection {
        val syn = appSegment(TcpFlags.SYN, seq = appSeqStart, ack = 0, window = window, mss = synMss)
        val seg = TcpPacketCodec.parse(syn, syn.size)!!
        conn = TcpConnection(appAddr, 40000, remoteAddr, 443, seg, mtu, io, ::emit, { now }, isn)
        appSeq = (appSeqStart + 1) and 0xFFFFFFFFL
        return conn
    }

    private fun establish(isn: Long = 777, window: Int = 65_535) {
        open(isn = isn, window = window)
        conn.onRemoteConnected()
        appAck = (isn + 1) and 0xFFFFFFFFL
        deliver(appSegment(TcpFlags.ACK, window = window))
        assertEquals(TcpState.ESTABLISHED, conn.state)
        out.clear(); raw.clear()
    }

    private fun payloadOf(s: TcpSegment, p: ByteArray) = p.copyOfRange(s.payloadOffset, s.payloadOffset + s.payloadLength)

    @Test fun handshakeWaitsForTheRemoteConnectionThenSendsSynAckWithOurMss() {
        open(mtu = 1400, synMss = 1460)
        assertTrue("nothing is sent before the remote connects", out.isEmpty())
        conn.onRemoteConnected()
        val sa = out.single()
        assertTrue(sa.syn && sa.ackFlag)
        assertEquals(777L, sa.seq) // our ISN
        assertEquals(appSeqStart + 1, sa.ack)
        assertEquals(1360, sa.mss) // the smaller of the app's MSS and what fits the tunnel MTU
        assertEquals(TcpState.SYN_ACK_SENT, conn.state)
        appAck = 778
        deliver(appSegment(TcpFlags.ACK))
        assertEquals(TcpState.ESTABLISHED, conn.state)
    }

    @Test fun aRefusedConnectionIsAnsweredWithAReset() {
        open()
        conn.onRemoteConnectFailed()
        val r = out.single()
        assertTrue(r.rst && r.ackFlag)
        assertEquals(appSeqStart + 1, r.ack)
        assertTrue(conn.isClosed && io.closed)
    }

    @Test fun dataFromTheAppReachesTheRemoteAndIsAcknowledged() {
        establish()
        val data = "GET / HTTP/1.1".toByteArray()
        deliver(appSegment(TcpFlags.ACK or TcpFlags.PSH, data))
        assertArrayEquals(data, io.written.toByteArray())
        val ack = out.last()
        assertEquals(appSeqStart + 1 + data.size, ack.ack)
        assertTrue(ack.payloadLength == 0 && !ack.syn)
        // A bare ACK from the app needs no answer.
        out.clear(); appSeq += data.size; appAck = 778
        deliver(appSegment(TcpFlags.ACK))
        assertTrue(out.isEmpty())
    }

    @Test fun duplicatesAreNotWrittenTwiceAndGapsAreNotAccepted() {
        establish()
        val first = appSegment(TcpFlags.ACK, "abc".toByteArray())
        deliver(first); deliver(first)
        assertEquals("abc", io.written.toString())
        deliver(appSegment(TcpFlags.ACK, "zzz".toByteArray(), seq = appSeq + 100)) // a gap
        assertEquals("abc", io.written.toString())
        assertEquals(appSeqStart + 1 + 3, out.last().ack) // still asking for the next byte in order
        // A retransmission that overlaps what was already received only adds the new bytes.
        deliver(appSegment(TcpFlags.ACK, "abcdef".toByteArray()))
        assertEquals("abcdef", io.written.toString())
    }

    @Test fun dataFromTheRemoteIsCutIntoSegmentsAndHeldToTheAppsWindow() {
        establish(window = 3_000)
        io.toRead += ByteArray(10_000) { (it % 251).toByte() }
        conn.onRemoteReadable()
        val sent = out.toList()
        assertTrue(sent.all { it.payloadLength <= 1460 })
        assertEquals("only the app's window may be in flight", 3_000, sent.sumOf { it.payloadLength })
        assertEquals(778L, sent.first().seq)
        assertFalse(conn.wantsRead)
        // The app acknowledges everything and opens its window again.
        out.clear()
        appAck = 778 + 3_000
        deliver(appSegment(TcpFlags.ACK, window = 3_000))
        assertEquals(3_000, out.sumOf { it.payloadLength })
        assertEquals(778L + 3_000, out.first().seq)
    }

    @Test fun lostSegmentsAreResentThenTheConnectionIsReset() {
        establish()
        io.toRead += "hello".toByteArray()
        conn.onRemoteReadable()
        assertEquals(1, out.size)
        out.clear()
        now += 900; conn.tick(now)
        assertTrue(out.isEmpty())
        now += 200; conn.tick(now)
        assertEquals("hello", String(raw.last(), out.single().payloadOffset, 5))
        out.clear()
        repeat(10) { now += 10_000; conn.tick(now) }
        assertTrue(conn.isClosed)
        assertTrue(out.any { it.rst })
    }

    @Test fun aSlowRemoteSocketShrinksTheWindowAndReopensIt() {
        establish()
        io.writeLimit = 0
        val chunk = ByteArray(1400) { 1 }
        var seq = appSeq
        var windowSeen = 65_535
        for (i in 0 until 60) {
            deliver(appSegment(TcpFlags.ACK, chunk, seq = seq)); seq += chunk.size
            windowSeen = out.last().window
            if (windowSeen == 0) break
        }
        assertEquals("the window closes once the buffer is full", 0, windowSeen)
        assertTrue(conn.wantsWrite)
        out.clear()
        io.writeLimit = Int.MAX_VALUE
        conn.onRemoteWritable()
        assertEquals("a window update tells the app to go on", TcpConnection.CAPACITY, out.last().window)
        assertFalse(conn.wantsWrite)
        assertEquals("every byte the buffer accepted arrived", TcpConnection.CAPACITY, io.written.size()) // the last chunk was only partly taken; the app would have honoured the window
    }

    @Test fun appClosesFirstThenRemoteCloses() {
        establish()
        deliver(appSegment(TcpFlags.ACK or TcpFlags.FIN))
        assertTrue(io.shutdown)
        assertEquals(TcpState.CLOSE_WAIT, conn.state)
        assertEquals(appSeqStart + 2, out.last().ack) // the FIN counts as one
        io.toRead += "bye".toByteArray(); io.eof = true
        conn.onRemoteReadable()
        val fin = out.last()
        assertTrue(fin.fin)
        assertEquals(TcpState.LAST_ACK, conn.state)
        appSeq += 1; appAck = 778 + 3 + 1
        deliver(appSegment(TcpFlags.ACK))
        assertTrue(conn.isClosed && io.closed)
    }

    @Test fun remoteClosesFirstThenAppCloses() {
        establish()
        io.eof = true
        conn.onRemoteReadable()
        assertTrue(out.last().fin)
        assertEquals(TcpState.FIN_SENT, conn.state)
        appAck = 779
        deliver(appSegment(TcpFlags.ACK)) // acknowledges our FIN
        assertFalse(conn.isClosed)
        deliver(appSegment(TcpFlags.ACK or TcpFlags.FIN))
        assertTrue(conn.isClosed)
    }

    @Test fun anAppFinWaitsForBufferedDataBeforeShuttingTheRemoteDown() {
        establish()
        io.writeLimit = 0
        deliver(appSegment(TcpFlags.ACK or TcpFlags.FIN, "tail".toByteArray()))
        assertFalse("data is still buffered", io.shutdown)
        io.writeLimit = Int.MAX_VALUE
        conn.onRemoteWritable()
        assertEquals("tail", io.written.toString())
        assertTrue(io.shutdown)
    }

    @Test fun aResetFromTheAppClosesEverything() {
        establish()
        deliver(appSegment(TcpFlags.RST))
        assertTrue(conn.isClosed && io.closed)
        assertTrue(out.isEmpty())
    }

    @Test fun aFailingRemoteSocketResetsTheApp() {
        establish()
        io.failRead = true
        conn.onRemoteReadable()
        assertTrue(conn.isClosed)
        assertTrue(out.last().rst)
    }

    @Test fun sequenceNumbersWrapAround() {
        appSeqStart = 0xFFFFFFF0L
        establish(isn = 0xFFFFFFFAL)
        deliver(appSegment(TcpFlags.ACK, ByteArray(40) { 7 }))
        assertEquals(40, io.written.size())
        assertEquals(0xFFFFFFF1L + 40 - 0x1_0000_0000L, out.last().ack)
        io.toRead += ByteArray(30)
        conn.onRemoteReadable()
        assertEquals((0xFFFFFFFBL + 0), out.last().seq)
        appAck = (0xFFFFFFFBL + 30) and 0xFFFFFFFFL
        appSeq = (appSeq + 40) and 0xFFFFFFFFL
        deliver(appSegment(TcpFlags.ACK))
        assertTrue(conn.state == TcpState.ESTABLISHED)
        io.toRead += ByteArray(10); out.clear()
        conn.onRemoteReadable()
        assertEquals((0xFFFFFFFBL + 30) and 0xFFFFFFFFL, out.single().seq)
    }
}
