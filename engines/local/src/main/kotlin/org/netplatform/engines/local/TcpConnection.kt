package org.netplatform.engines.local

import java.net.InetAddress
import java.util.ArrayDeque

/** The far end of a relayed connection: a non-blocking socket, or a fake in tests. */
internal interface RemoteIo {
    /** Bytes written now; may be 0 when the socket's buffer is full. Throws IOException when the socket failed. */
    fun write(data: ByteArray, offset: Int, length: Int): Int

    /** Bytes read now; 0 when nothing is waiting, -1 at the end of the stream. Throws IOException on failure. */
    fun read(into: ByteArray, offset: Int, length: Int): Int
    fun shutdownOutput()
    fun close()
}

internal enum class TcpState { CONNECTING, SYN_ACK_SENT, ESTABLISHED, CLOSE_WAIT, FIN_SENT, LAST_ACK, CLOSED }

/**
 * One app TCP connection, ended on this device. The app talks to this object as if it were the
 * server (the packets travel over the tunnel's local link); this object relays the bytes over
 * [io], a real connection made by a protected socket. It is not a general TCP stack: the link is
 * local and in order, so it takes in-order segments only (anything else is answered with a plain
 * ACK so the app resends), uses no window scaling, SACK or timestamps, and keeps all buffers bounded.
 *
 * Methods are synchronized because packets arrive on the tunnel thread and socket events on the
 * forwarder thread.
 */
internal class TcpConnection(
    private val app: InetAddress,
    private val appPort: Int,
    private val remote: InetAddress,
    private val remotePort: Int,
    syn: TcpSegment,
    mtu: Int,
    private val io: RemoteIo,
    private val emit: (ByteArray) -> Boolean,
    private val clock: () -> Long,
    private val iss: Long,
) {
    private class Seg(val seq: Long, val data: ByteArray, val fin: Boolean, var sentAt: Long, var retries: Int) {
        val span: Long get() = data.size + if (fin) 1L else 0L
    }

    var state = TcpState.CONNECTING
        private set
    @Volatile var lastActivity = clock()
        private set

    private val mss = minOf(syn.mss ?: DEFAULT_MSS, mtu - (if (app.address.size == 16) 60 else 40)).coerceAtLeast(MIN_MSS)
    private var rcvNxt = (syn.seq + 1) and MASK
    private var sndUna = iss
    private var sndNxt = iss
    private var appWindow = syn.window
    private val inflight = ArrayDeque<Seg>()
    private var inflightBytes = 0L
    private var synSentAt = 0L
    private var synRetries = 0
    private val pending = ByteArray(CAPACITY) // bytes from the app not yet written to the remote socket
    private var pendingStart = 0
    private var pendingSize = 0
    private var remoteEof = false
    private var finQueued = false
    private var finAcked = false
    private var appFin = false
    private var appFinShutdown = false
    private var lastAdvertised = CAPACITY

    val wantsRead: Boolean @Synchronized get() =
        (state == TcpState.ESTABLISHED || state == TcpState.CLOSE_WAIT) && !remoteEof &&
            inflightBytes < appWindow && inflight.size < MAX_INFLIGHT
    val wantsWrite: Boolean @Synchronized get() = pendingSize > 0 && state != TcpState.CLOSED
    val isClosed: Boolean @Synchronized get() = state == TcpState.CLOSED

    @Synchronized fun onRemoteConnected() {
        if (state != TcpState.CONNECTING) return
        sendSynAck()
        sndNxt = (iss + 1) and MASK
        state = TcpState.SYN_ACK_SENT
    }

    @Synchronized fun onRemoteConnectFailed() {
        if (state != TcpState.CONNECTING && state != TcpState.SYN_ACK_SENT) return
        // Refuse the app's SYN the way a closed port would.
        emit(TcpPacketCodec.build(remote, remotePort, app, appPort, 0, rcvNxt, TcpFlags.RST or TcpFlags.ACK, 0))
        close()
    }

    /** Resets the connection towards the app and releases the remote socket. */
    @Synchronized fun abort() {
        if (state == TcpState.CLOSED) return
        if (state != TcpState.CONNECTING) {
            emit(TcpPacketCodec.build(remote, remotePort, app, appPort, sndNxt, rcvNxt, TcpFlags.RST or TcpFlags.ACK, 0))
        }
        close()
    }

    @Synchronized fun onSegment(seg: TcpSegment, packet: ByteArray) {
        lastActivity = clock()
        if (state == TcpState.CLOSED) return
        if (seg.rst) { close(); return }
        if (seg.syn) { return } // a repeated SYN: the SYN-ACK is resent by tick() if needed
        when (state) {
            TcpState.CONNECTING -> return
            TcpState.SYN_ACK_SENT -> {
                if (!seg.ackFlag || seg.ack != sndNxt) return
                sndUna = sndNxt
                appWindow = seg.window
                state = TcpState.ESTABLISHED
            }
            else -> Unit
        }
        if (seg.ackFlag) handleAck(seg)
        handleData(seg, packet)
        pump()
        finishIfDone()
    }

    @Synchronized fun onRemoteReadable() {
        if (state == TcpState.CLOSED) return
        lastActivity = clock()
        pump()
        finishIfDone()
    }

    @Synchronized fun onRemoteWritable() {
        if (state == TcpState.CLOSED) return
        try { flushPending() } catch (_: java.io.IOException) { abort(); return }
        maybeShutdownOutput()
        // Tell the app when room has opened up after the window was nearly closed.
        if (lastAdvertised < mss && window() >= mss) sendAck()
        finishIfDone()
    }

    @Synchronized fun tick(now: Long) {
        if (state == TcpState.CLOSED) return
        if (state == TcpState.SYN_ACK_SENT && now - synSentAt > RTO) {
            if (++synRetries > MAX_RETRIES) { abort(); return }
            sendSynAck()
        }
        val head = inflight.peekFirst() ?: return
        val rto = (RTO shl head.retries.coerceAtMost(3)).coerceAtMost(MAX_RTO)
        if (now - head.sentAt > rto) {
            if (++head.retries > MAX_RETRIES) { abort(); return }
            head.sentAt = now
            emit(segmentPacket(head))
        }
    }

    // --- app to remote -------------------------------------------------------------------

    private fun handleAck(seg: TcpSegment) {
        val ack = seg.ack
        if (!seqLeq(sndUna, ack) || !seqLeq(ack, sndNxt)) return
        appWindow = seg.window
        if (ack == sndUna) return
        sndUna = ack
        while (true) {
            val head = inflight.peekFirst() ?: break
            if (!seqLeq((head.seq + head.span) and MASK, ack)) break
            inflight.pollFirst()
            inflightBytes -= head.span
            if (head.fin) finAcked = true
        }
    }

    private fun handleData(seg: TcpSegment, packet: ByteArray) {
        if (state == TcpState.CLOSE_WAIT || state == TcpState.LAST_ACK) {
            // The app already closed its side; anything but an ACK is answered with our position.
            if (seg.payloadLength > 0) sendAck()
            return
        }
        val hasSpan = seg.payloadLength > 0 || seg.fin
        if (!hasSpan) return
        val behind = seqLt(seg.seq, rcvNxt)
        if (!behind && seg.seq != rcvNxt) { sendAck(); return } // a gap: ask the app to resend
        val skip = if (behind) (rcvNxt - seg.seq) and MASK else 0L
        val span = seg.payloadLength.toLong() + if (seg.fin) 1 else 0
        if (skip >= span) { sendAck(); return } // nothing new: it was all received before
        val skipData = minOf(skip, seg.payloadLength.toLong()).toInt()
        val dataStart = seg.payloadOffset + skipData
        val dataLength = seg.payloadLength - skipData
        var accepted = 0
        if (dataLength > 0) {
            try { accepted = accept(packet, dataStart, dataLength) } catch (_: java.io.IOException) { abort(); return }
            rcvNxt = (rcvNxt + accepted) and MASK
        }
        if (seg.fin && accepted == dataLength && !appFin) {
            appFin = true
            rcvNxt = (rcvNxt + 1) and MASK
            if (state == TcpState.ESTABLISHED) state = TcpState.CLOSE_WAIT
            else if (state == TcpState.FIN_SENT) state = TcpState.LAST_ACK
            maybeShutdownOutput()
        }
        sendAck()
    }

    /** Writes straight to the socket when nothing is waiting, and keeps the rest (up to the window we advertised). */
    private fun accept(packet: ByteArray, offset: Int, length: Int): Int {
        val take = minOf(length, CAPACITY - pendingSize)
        if (take <= 0) return 0
        var written = 0
        if (pendingSize == 0) written = io.write(packet, offset, take).coerceIn(0, take)
        val rest = take - written
        if (rest > 0) {
            val end = (pendingStart + pendingSize) % CAPACITY
            val first = minOf(rest, CAPACITY - end)
            System.arraycopy(packet, offset + written, pending, end, first)
            if (rest > first) System.arraycopy(packet, offset + written + first, pending, 0, rest - first)
            pendingSize += rest
        }
        return take
    }

    private fun flushPending() {
        while (pendingSize > 0) {
            val chunk = minOf(pendingSize, CAPACITY - pendingStart)
            val n = io.write(pending, pendingStart, chunk)
            if (n <= 0) return
            pendingStart = (pendingStart + n) % CAPACITY
            pendingSize -= n
        }
    }

    private fun maybeShutdownOutput() {
        if (appFin && !appFinShutdown && pendingSize == 0) {
            appFinShutdown = true
            try { io.shutdownOutput() } catch (_: java.io.IOException) { }
        }
    }

    // --- remote to app -------------------------------------------------------------------

    private fun pump() {
        if (state != TcpState.ESTABLISHED && state != TcpState.CLOSE_WAIT) return
        while (!remoteEof && inflight.size < MAX_INFLIGHT) {
            val budget = minOf(appWindow.toLong() - inflightBytes, mss.toLong()).toInt()
            if (budget <= 0) return
            val buf = ByteArray(budget)
            val n = try { io.read(buf, 0, budget) } catch (_: java.io.IOException) { abort(); return }
            if (n == 0) return
            if (n < 0) { remoteEof = true; break }
            send(Seg(sndNxt, if (n == budget) buf else buf.copyOf(n), false, clock(), 0))
        }
        if (remoteEof && !finQueued) {
            finQueued = true
            send(Seg(sndNxt, ByteArray(0), true, clock(), 0))
            state = if (state == TcpState.CLOSE_WAIT) TcpState.LAST_ACK else TcpState.FIN_SENT
        }
    }

    private fun send(s: Seg) {
        inflight.addLast(s)
        inflightBytes += s.span
        sndNxt = (sndNxt + s.span) and MASK
        emit(segmentPacket(s))
    }

    private fun segmentPacket(s: Seg): ByteArray = TcpPacketCodec.build(
        remote, remotePort, app, appPort, s.seq, rcvNxt,
        TcpFlags.ACK or (if (s.fin) TcpFlags.FIN else TcpFlags.PSH), advertise(), s.data, 0, s.data.size,
    )

    private fun sendSynAck() {
        synSentAt = clock()
        emit(TcpPacketCodec.build(remote, remotePort, app, appPort, iss, rcvNxt, TcpFlags.SYN or TcpFlags.ACK, advertise(), mssOption = mss))
    }

    private fun sendAck() {
        emit(TcpPacketCodec.build(remote, remotePort, app, appPort, sndNxt, rcvNxt, TcpFlags.ACK, advertise()))
    }

    private fun window() = minOf(MAX_WINDOW, CAPACITY - pendingSize)
    private fun advertise(): Int = window().also { lastAdvertised = it }

    private fun finishIfDone() {
        if (state != TcpState.CLOSED && finAcked && appFin) close()
    }

    private fun close() {
        state = TcpState.CLOSED
        inflight.clear(); inflightBytes = 0; pendingSize = 0
        try { io.close() } catch (_: RuntimeException) { }
    }

    companion object {
        const val CAPACITY = 65_535
        private const val MAX_WINDOW = 65_535
        private const val DEFAULT_MSS = 536
        private const val MIN_MSS = 88
        private const val MAX_INFLIGHT = 64
        private const val RTO = 1_000L
        private const val MAX_RTO = 8_000L
        private const val MAX_RETRIES = 6
        private const val MASK = 0xFFFFFFFFL

        fun seqLt(a: Long, b: Long) = ((a - b) and MASK) > 0x7FFFFFFFL
        fun seqLeq(a: Long, b: Long) = a == b || seqLt(a, b)
    }
}
