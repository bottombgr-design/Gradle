package org.netplatform.core.engineapi


/**
 * Where the dispatcher exchanges raw IP packets with an IP-tunnel engine (spec 3.3).
 * Both directions are bounded: a full queue refuses the packet instead of growing.
 */
interface IpPacketPort {
    /** Hands a packet from the tunnel to the engine for sending. False if refused (full or closed). */
    fun send(packet: ByteArray, length: Int): Boolean

    /**
     * Waits up to [timeoutMillis] for a packet from the engine, to be written to the tunnel.
     * Returns its length, 0 on timeout, or -1 once the port is closed.
     */
    fun receive(buffer: ByteArray, timeoutMillis: Long): Int
}
