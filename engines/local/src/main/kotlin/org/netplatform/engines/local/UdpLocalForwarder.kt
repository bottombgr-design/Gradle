package org.netplatform.engines.local

import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import org.netplatform.core.engineapi.IpPacketPort

data class LocalForwarderStats(
    val activeFlows: Int,
    val uplinkDatagrams: Long,
    /** Packets that are not plain UDP (TCP, ICMP, fragments, extension headers). They are dropped. */
    val unsupported: Long,
    /** Destinations never contacted: loopback, multicast, broadcast, unspecified, port 0. */
    val blockedDestinations: Long,
    val flowLimitRefused: Long,
    val protectFailed: Long,
    val sendFailed: Long,
    val downlinkDatagrams: Long,
    /** Replies dropped because they did not fit the tunnel MTU or the queue was full. */
    val downlinkDropped: Long,
)

/**
 * The Local Monitor forwarder, UDP only: it relays an app's UDP datagrams to their real
 * destinations over the device's own network and returns the replies as IP packets. There is no
 * remote gateway and no encryption; traffic leaves the phone exactly as the app sent it. That is
 * what "local" means, and the product says so. TCP is not forwarded yet and is dropped, never
 * sent some other way.
 *
 * Every socket is passed to [protect] before it is used, so the forwarder's own traffic does not
 * re-enter the tunnel. If protecting fails, the datagram is dropped.
 *
 * Bounded everywhere: [maxFlows] sockets, [queueCapacity] queued replies, one reply buffer.
 */
class UdpLocalForwarder(
    private val mtu: Int,
    private val protect: (DatagramSocket) -> Boolean,
    private val maxFlows: Int = 256,
    private val idleMillis: Long = 60_000,
    queueCapacity: Int = 512,
    /** Replies are queued here; [LocalForwarder] shares one queue between UDP and TCP. */
    private val downlink: LinkedBlockingQueue<ByteArray> = LinkedBlockingQueue(queueCapacity),
    private val clock: () -> Long = System::currentTimeMillis,
    /** For tests only: lets the forwarder reach the local machine. The product never sets it. */
    private val allowLoopback: Boolean = false,
) : IpPacketPort, AutoCloseable {
    private class Flow(
        val channel: DatagramChannel, val appAddress: InetAddress, val appPort: Int,
        val remote: InetAddress, val remotePort: Int, @Volatile var lastUsed: Long,
    )

    private data class FlowKey(val app: InetAddress, val appPort: Int, val remote: InetAddress, val remotePort: Int)

    private val selector: Selector = Selector.open()
    private val flows = HashMap<FlowKey, Flow>() // guarded by flowLock
    private val flowLock = Any()
    private val pendingRegistrations = ConcurrentLinkedQueue<Flow>()
    private val closed = AtomicBoolean(false)

    private val uplink = AtomicLong(); private val unsupported = AtomicLong(); private val blocked = AtomicLong()
    private val flowLimit = AtomicLong(); private val protectFailed = AtomicLong(); private val sendFailed = AtomicLong()
    private val down = AtomicLong(); private val downDropped = AtomicLong()

    private val thread = Thread({ loop() }, "local-udp-forwarder").apply { isDaemon = true; start() }

    fun stats(): LocalForwarderStats = LocalForwarderStats(
        synchronized(flowLock) { flows.size }, uplink.get(), unsupported.get(), blocked.get(), flowLimit.get(),
        protectFailed.get(), sendFailed.get(), down.get(), downDropped.get(),
    )

    override fun send(packet: ByteArray, length: Int): Boolean {
        if (closed.get()) return false
        val d = UdpPacketCodec.parse(packet, length) ?: run { unsupported.incrementAndGet(); return false }
        if (isBlocked(d.destination, d.destinationPort)) { blocked.incrementAndGet(); return false }
        val key = FlowKey(d.source, d.sourcePort, d.destination, d.destinationPort)
        val flow = synchronized(flowLock) { flows[key] } ?: open(key) ?: return false
        flow.lastUsed = clock()
        return try {
            flow.channel.write(ByteBuffer.wrap(packet, d.offset, d.length))
            uplink.incrementAndGet()
            true
        } catch (_: java.io.IOException) {
            sendFailed.incrementAndGet()
            closeFlow(flow)
            false
        }
    }

    private fun open(key: FlowKey): Flow? {
        synchronized(flowLock) {
            if (flows.size >= maxFlows) { flowLimit.incrementAndGet(); return null }
        }
        val channel = try { DatagramChannel.open() } catch (_: java.io.IOException) { sendFailed.incrementAndGet(); return null }
        try {
            if (!protect(channel.socket())) { protectFailed.incrementAndGet(); channel.close(); return null }
            channel.connect(InetSocketAddress(key.remote, key.remotePort))
            channel.configureBlocking(false)
        } catch (_: java.io.IOException) {
            sendFailed.incrementAndGet(); runCatching { channel.close() }; return null
        } catch (_: RuntimeException) {
            protectFailed.incrementAndGet(); runCatching { channel.close() }; return null
        }
        val flow = Flow(channel, key.app, key.appPort, key.remote, key.remotePort, clock())
        synchronized(flowLock) {
            if (flows.size >= maxFlows || closed.get()) { runCatching { channel.close() }; flowLimit.incrementAndGet(); return null }
            flows[key] = flow
        }
        pendingRegistrations += flow
        selector.wakeup()
        return flow
    }

    override fun receive(buffer: ByteArray, timeoutMillis: Long): Int {
        if (closed.get()) return -1
        val p = downlink.poll(timeoutMillis, TimeUnit.MILLISECONDS) ?: return if (closed.get()) -1 else 0
        if (closed.get()) return -1
        if (p.size > buffer.size) { downDropped.incrementAndGet(); return 0 } // cannot happen with the dispatcher's buffer
        p.copyInto(buffer)
        return p.size
    }

    private fun loop() {
        val read = ByteBuffer.allocate(MAX_DATAGRAM)
        var lastSweep = clock()
        try {
            while (!closed.get()) {
                selector.select(500)
                while (true) {
                    val f = pendingRegistrations.poll() ?: break
                    try { f.channel.register(selector, SelectionKey.OP_READ, f) } catch (_: ClosedChannelException) { }
                }
                val keys = selector.selectedKeys().iterator()
                while (keys.hasNext()) {
                    val k = keys.next(); keys.remove()
                    val f = k.attachment() as Flow
                    try {
                        // One datagram per readiness event is enough; select returns again at once if more wait.
                        read.clear()
                        if (f.channel.read(read) > 0) {
                            read.flip()
                            deliver(f, read)
                        }
                    } catch (_: java.io.IOException) {
                        closeFlow(f)
                    } catch (_: java.nio.channels.CancelledKeyException) { }
                }
                val now = clock()
                if (now - lastSweep > 1_000) { lastSweep = now; sweep(now) }
            }
        } finally {
            runCatching { selector.close() }
        }
    }

    private fun deliver(f: Flow, data: ByteBuffer) {
        f.lastUsed = clock()
        val n = data.remaining()
        val headers = if (f.appAddress.address.size == 16) 48 else 28
        if (headers + n > mtu) { downDropped.incrementAndGet(); return }
        val payload = ByteArray(n).also { data.get(it) }
        val packet = UdpPacketCodec.build(f.remote, f.remotePort, f.appAddress, f.appPort, payload, n)
        down.incrementAndGet() // counted before it is visible to receive()
        if (!downlink.offer(packet)) { down.decrementAndGet(); downDropped.incrementAndGet() }
    }

    private fun sweep(now: Long) {
        val stale = synchronized(flowLock) { flows.values.filter { now - it.lastUsed > idleMillis } }
        stale.forEach { closeFlow(it) }
    }

    private fun closeFlow(f: Flow) {
        synchronized(flowLock) { flows.values.remove(f) }
        runCatching { f.channel.close() }
    }

    /** Never contact the device itself, multicast, broadcast, the unspecified address, or port 0. */
    private fun isBlocked(address: InetAddress, port: Int) =
        port == 0 || (address.isLoopbackAddress && !allowLoopback) || address.isAnyLocalAddress || address.isMulticastAddress ||
            address.address.let { it.size == 4 && it.all { b -> b == 0xFF.toByte() } }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        selector.wakeup()
        val all = synchronized(flowLock) { flows.values.toList().also { flows.clear() } }
        all.forEach { runCatching { it.channel.close() } }
        thread.join(2_000)
    }

    private companion object {
        const val MAX_DATAGRAM = 65_535
    }
}
