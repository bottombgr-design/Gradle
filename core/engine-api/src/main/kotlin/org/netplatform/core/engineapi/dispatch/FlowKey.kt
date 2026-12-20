package org.netplatform.core.engineapi.dispatch

import java.net.InetAddress
import org.netplatform.core.tun.PacketInfo

/**
 * Identifies one flow by its protocol, addresses and ports. Ports are 0 for protocols without
 * them, and for IPv6 packets with extension headers (the classifier does not walk them).
 */
data class FlowKey(
    val protocol: Int,
    val source: InetAddress,
    val sourcePort: Int,
    val destination: InetAddress,
    val destinationPort: Int,
) {
    /** The key the answers to this flow carry. */
    fun reversed() = FlowKey(protocol, destination, destinationPort, source, sourcePort)
}

sealed interface Classification {
    data class Flow(val key: FlowKey) : Classification

    /**
     * An IPv4 fragment. Later fragments carry no ports, so they cannot be matched to a flow;
     * they are refused and counted instead of being guessed at.
     */
    data object Fragment : Classification

    /** A TCP or UDP packet too short to hold its ports. */
    data object Malformed : Classification
}

/** Reads the ports of a packet that already passed the IP header checks of [org.netplatform.core.tun.PacketParser]. */
object FlowClassifier {
    private const val TCP = 6
    private const val UDP = 17

    fun classify(info: PacketInfo, buffer: ByteArray, length: Int): Classification {
        val headerLength = if (info.version == 4) {
            val flagsAndOffset = ((buffer[6].toInt() and 0xFF) shl 8) or (buffer[7].toInt() and 0xFF)
            if (flagsAndOffset and 0x3FFF != 0) return Classification.Fragment // MF flag or offset
            (buffer[0].toInt() and 0x0F) * 4
        } else {
            40
        }
        var sourcePort = 0
        var destinationPort = 0
        if (info.protocol == TCP || info.protocol == UDP) {
            if (length < headerLength + 4) return Classification.Malformed
            sourcePort = ((buffer[headerLength].toInt() and 0xFF) shl 8) or (buffer[headerLength + 1].toInt() and 0xFF)
            destinationPort = ((buffer[headerLength + 2].toInt() and 0xFF) shl 8) or (buffer[headerLength + 3].toInt() and 0xFF)
        }
        return Classification.Flow(FlowKey(info.protocol, info.source, sourcePort, info.destination, destinationPort))
    }
}
