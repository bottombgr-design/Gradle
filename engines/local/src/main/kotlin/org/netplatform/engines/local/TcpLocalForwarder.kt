package org.netplatform.engines.local

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class TcpForwarderStats(
    val activeConnections: Int,
    val opened: Long,
    val refused: Long,
    val connectFailed: Long,
    val blockedDestinations: Long,
    val limitRefused: Long,
    val protectFailed: Long,
    val resetUnknown: Long,
)

/**
 * The TCP half of the Local Monitor. Each app connection is ended on the device by a
 * [TcpConnection] and relayed over a real, protected socket to the real destination. No payload
 * is inspected or stored. If a destination cannot be reached the app gets a reset; traffic is
 * never sent any other way.
 */
internal class TcpLocalForwarder(
    private val mtu: Int,
    private val protect: (Socket) -> Boolean,
    private val downlink: LinkedBlockingQueue<ByteArray>,
    private val maxConnections: Int = 128,
    private val connectTimeoutMillis: Long = 10_000,
    private val idleMillis: Long = 300_000,
    private val clock: () -> Long = System::currentTimeMillis,
    /** For tests only. The product never sets it. */
    private val allowLoopback: Boolean = false,
) : AutoCloseable {
    private data class Key(val app: InetAddress, val appPort: Int, val remote: InetAddress, val remotePort: Int)

    private class Conn(val key: Key, val channel: SocketChannel, var tcp: TcpConnection?, val started: Long) {
        @Volatile var connected = false
        var selectionKey: SelectionKey? = null
    }

    private inner class ChannelIo(val channel: SocketChannel) : RemoteIo {
        override fun write(data: ByteArray, offset: Int, length: Int): Int = channel.write(ByteBuffer.wrap(data, offset, length))
        override fun read(into: ByteArray, offset: Int, length: Int): Int = channel.read(ByteBuffer.wrap(into, offset, length))
        override fun shutdownOutput() { try { channel.shutdownOutput() } catch (_: java.io.IOException) { } }
        override fun close() { runCatching { channel.close() } }
    }

    private val selector: Selector = Selector.open()
    private val conns = HashMap<Key, Conn>()
    private val lock = Any()
    private val newConns = ConcurrentLinkedQueue<Conn>()
    private val closed = AtomicBoolean(false)
    private val random = java.security.SecureRandom()

    private val opened = AtomicLong(); private val refused = AtomicLong(); private val connectFailed = AtomicLong()
    private val blocked = AtomicLong(); private val limit = AtomicLong(); private val protectFailed = AtomicLong()
    private val resets = AtomicLong()

    private val thread = Thread({ loop() }, "local-tcp-forwarder").apply { isDaemon = true; start() }

    fun stats() = TcpForwarderStats(
        synchronized(lock) { conns.size }, opened.get(), refused.get(), connectFailed.get(), blocked.get(),
        limit.get(), protectFailed.get(), resets.get(),
    )

    private fun emit(p: ByteArray): Boolean = downlink.offer(p)

    /** Handles one TCP packet from the app. Returns false when it was dropped or answered with a reset. */
    fun send(packet: ByteArray, length: Int): Boolean {
        if (closed.get()) return false
        val seg = TcpPacketCodec.parse(packet, length) ?: return false
        val key = Key(seg.source, seg.sourcePort, seg.destination, seg.destinationPort)
        val existing = synchronized(lock) { conns[key] }
        if (existing != null) {
            existing.tcp?.onSegment(seg, packet)
            selector.wakeup()
            return true
        }
        if (seg.rst) return false
        if (!(seg.syn && !seg.ackFlag)) {
            // Not part of any connection we know: tell the app, as a host without the connection would.
            resets.incrementAndGet()
            val ack = seg.ackFlag
            emit(
                if (ack) TcpPacketCodec.build(seg.destination, seg.destinationPort, seg.source, seg.sourcePort, seg.ack, 0, TcpFlags.RST, 0)
                else TcpPacketCodec.build(
                    seg.destination, seg.destinationPort, seg.source, seg.sourcePort, 0,
                    (seg.seq + seg.payloadLength + (if (seg.fin) 1 else 0)) and 0xFFFFFFFFL, TcpFlags.RST or TcpFlags.ACK, 0,
                ),
            )
            return false
        }
        if (isBlocked(seg.destination, seg.destinationPort)) { blocked.incrementAndGet(); refuse(seg); return false }
        return open(key, seg, packet)
    }

    private fun refuse(seg: TcpSegment) {
        refused.incrementAndGet()
        emit(TcpPacketCodec.build(seg.destination, seg.destinationPort, seg.source, seg.sourcePort, 0, (seg.seq + 1) and 0xFFFFFFFFL, TcpFlags.RST or TcpFlags.ACK, 0))
    }

    private fun open(key: Key, seg: TcpSegment, packet: ByteArray): Boolean {
        synchronized(lock) { if (conns.size >= maxConnections) { limit.incrementAndGet(); refuse(seg); return false } }
        val channel = try { SocketChannel.open() } catch (_: java.io.IOException) { connectFailed.incrementAndGet(); refuse(seg); return false }
        try {
            if (!protect(channel.socket())) { protectFailed.incrementAndGet(); channel.close(); refuse(seg); return false }
            channel.configureBlocking(false)
            channel.connect(InetSocketAddress(key.remote, key.remotePort))
        } catch (_: java.io.IOException) {
            connectFailed.incrementAndGet(); runCatching { channel.close() }; refuse(seg); return false
        } catch (_: RuntimeException) {
            protectFailed.incrementAndGet(); runCatching { channel.close() }; refuse(seg); return false
        }
        val conn = Conn(key, channel, null, clock())
        conn.tcp = TcpConnection(key.app, key.appPort, key.remote, key.remotePort, seg, mtu, ChannelIo(channel), ::emit, clock, random.nextInt().toLong() and 0xFFFFFFFFL)
        synchronized(lock) {
            if (closed.get() || conns.size >= maxConnections) { runCatching { channel.close() }; limit.incrementAndGet(); refuse(seg); return false }
            conns[key] = conn
        }
        opened.incrementAndGet()
        newConns += conn
        selector.wakeup()
        return true
    }

    private fun loop() {
        var lastTick = clock()
        try {
            while (!closed.get()) {
                selector.select(250)
                while (true) {
                    val c = newConns.poll() ?: break
                    try {
                        c.selectionKey = c.channel.register(selector, SelectionKey.OP_CONNECT, c)
                        if (c.channel.isConnected) onConnected(c) // some platforms finish at once
                    } catch (_: java.io.IOException) { fail(c) } catch (_: java.nio.channels.ClosedChannelException) { fail(c) }
                }
                val it = selector.selectedKeys().iterator()
                while (it.hasNext()) {
                    val k = it.next(); it.remove()
                    val c = k.attachment() as Conn
                    try {
                        if (!k.isValid) continue
                        if (k.isConnectable && !c.connected) {
                            if (c.channel.finishConnect()) onConnected(c)
                        }
                        if (c.connected && k.isValid) {
                            if (k.isReadable) c.tcp?.onRemoteReadable()
                            if (k.isValid && k.isWritable) c.tcp?.onRemoteWritable()
                        }
                    } catch (_: java.io.IOException) {
                        fail(c)
                    } catch (_: java.nio.channels.CancelledKeyException) { }
                }
                val now = clock()
                if (now - lastTick >= 250) { lastTick = now; housekeeping(now) }
                updateInterest()
            }
        } finally {
            runCatching { selector.close() }
        }
    }

    private fun onConnected(c: Conn) {
        c.connected = true
        c.tcp?.onRemoteConnected()
    }

    private fun fail(c: Conn) {
        if (c.connected) c.tcp?.abort() else { connectFailed.incrementAndGet(); c.tcp?.onRemoteConnectFailed() }
        drop(c)
    }

    private fun updateInterest() {
        val all = synchronized(lock) { conns.values.toList() }
        for (c in all) {
            val k = c.selectionKey ?: continue
            if (!k.isValid) continue
            val tcp = c.tcp ?: continue
            try {
                k.interestOps(
                    if (!c.connected) SelectionKey.OP_CONNECT
                    else (if (tcp.wantsRead) SelectionKey.OP_READ else 0) or (if (tcp.wantsWrite) SelectionKey.OP_WRITE else 0),
                )
            } catch (_: java.nio.channels.CancelledKeyException) { }
        }
    }

    private fun housekeeping(now: Long) {
        val all = synchronized(lock) { conns.values.toList() }
        for (c in all) {
            val tcp = c.tcp ?: continue
            if (!c.connected && now - c.started > connectTimeoutMillis) { fail(c); continue }
            tcp.tick(now)
            if (tcp.isClosed) { drop(c); continue }
            if (now - tcp.lastActivity > idleMillis) { tcp.abort(); drop(c) }
        }
    }

    private fun drop(c: Conn) {
        synchronized(lock) { conns.remove(c.key) }
        runCatching { c.selectionKey?.cancel() }
        runCatching { c.channel.close() }
    }

    private fun isBlocked(address: InetAddress, port: Int) =
        port == 0 || (address.isLoopbackAddress && !allowLoopback) || address.isAnyLocalAddress || address.isMulticastAddress ||
            address.address.let { it.size == 4 && it.all { b -> b == 0xFF.toByte() } }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        selector.wakeup()
        val all = synchronized(lock) { conns.values.toList().also { conns.clear() } }
        all.forEach { runCatching { it.channel.close() } }
        thread.join(2_000)
    }
}
