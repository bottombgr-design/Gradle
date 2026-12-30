package org.netplatform.engines.local

import java.net.DatagramSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import org.netplatform.core.engineapi.IpPacketPort

/**
 * The Local Monitor forwarder: UDP and TCP are relayed over the device's own network through
 * protected sockets; every other protocol is dropped and counted. Replies of both kinds come out
 * of one queue.
 */
class LocalForwarder(
    mtu: Int,
    protectUdp: (DatagramSocket) -> Boolean,
    protectTcp: (Socket) -> Boolean,
    queueCapacity: Int = 512,
    allowLoopback: Boolean = false,
) : IpPacketPort, AutoCloseable {
    private val queue = LinkedBlockingQueue<ByteArray>(queueCapacity)
    private val udp = UdpLocalForwarder(mtu, protectUdp, downlink = queue, allowLoopback = allowLoopback)
    private val tcp = TcpLocalForwarder(mtu, protectTcp, queue, allowLoopback = allowLoopback)

    fun udpStats(): LocalForwarderStats = udp.stats()
    fun tcpStats(): TcpForwarderStats = tcp.stats()

    override fun send(packet: ByteArray, length: Int): Boolean =
        if (protocolOf(packet, length) == 6) tcp.send(packet, length) else udp.send(packet, length)

    override fun receive(buffer: ByteArray, timeoutMillis: Long): Int = udp.receive(buffer, timeoutMillis)

    override fun close() { tcp.close(); udp.close() }

    private fun protocolOf(p: ByteArray, length: Int): Int = when {
        length < 20 -> 0
        (p[0].toInt() shr 4) == 4 -> p[9].toInt() and 0xFF
        (p[0].toInt() shr 4) == 6 && length >= 40 -> p[6].toInt() and 0xFF
        else -> 0
    }
}
