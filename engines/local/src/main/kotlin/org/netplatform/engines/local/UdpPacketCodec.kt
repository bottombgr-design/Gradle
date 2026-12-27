package org.netplatform.engines.local

import java.net.InetAddress
import org.netplatform.core.tun.PacketParser
import org.netplatform.core.tun.ParseResult

/** A UDP datagram cut out of an IP packet. [offset] and [length] locate the payload in the packet. */
class UdpDatagram(
    val source: InetAddress,
    val sourcePort: Int,
    val destination: InetAddress,
    val destinationPort: Int,
    val offset: Int,
    val length: Int,
)

/** Reads and builds IPv4/IPv6 UDP packets. IPv6 extension headers and IPv4 fragments are not handled. */
internal object UdpPacketCodec {
    fun parse(packet: ByteArray, length: Int): UdpDatagram? {
        val info = (PacketParser.parse(packet, length) as? ParseResult.Valid)?.info ?: return null
        if (info.protocol != 17) return null
        val ipHeader: Int
        if (info.version == 4) {
            if ((u16(packet, 6) and 0x3FFF) != 0) return null // fragment: more-fragments flag or an offset
            ipHeader = (packet[0].toInt() and 0x0F) * 4
        } else {
            ipHeader = 40
        }
        if (info.totalLength < ipHeader + 8) return null
        val udpLength = u16(packet, ipHeader + 4)
        if (udpLength < 8 || ipHeader + udpLength > info.totalLength) return null
        return UdpDatagram(info.source, u16(packet, ipHeader), info.destination, u16(packet, ipHeader + 2), ipHeader + 8, udpLength - 8)
    }

    /** Builds a packet from [source]:[sourcePort] to [destination]:[destinationPort] carrying [payload]. */
    fun build(
        source: InetAddress, sourcePort: Int, destination: InetAddress, destinationPort: Int,
        payload: ByteArray, payloadLength: Int,
    ): ByteArray {
        val v6 = source.address.size == 16
        val ipHeader = if (v6) 40 else 20
        val udpLength = 8 + payloadLength
        val p = ByteArray(ipHeader + udpLength)
        val src = source.address
        val dst = destination.address
        if (v6) {
            p[0] = 0x60
            p[4] = (udpLength shr 8).toByte(); p[5] = udpLength.toByte()
            p[6] = 17; p[7] = 64
            src.copyInto(p, 8); dst.copyInto(p, 24)
        } else {
            p[0] = 0x45
            p[2] = (p.size shr 8).toByte(); p[3] = p.size.toByte()
            p[6] = 0x40 // don't fragment
            p[8] = 64; p[9] = 17
            src.copyInto(p, 12); dst.copyInto(p, 16)
            val sum = checksum(p, 0, 20, 0)
            p[10] = (sum shr 8).toByte(); p[11] = sum.toByte()
        }
        p[ipHeader] = (sourcePort shr 8).toByte(); p[ipHeader + 1] = sourcePort.toByte()
        p[ipHeader + 2] = (destinationPort shr 8).toByte(); p[ipHeader + 3] = destinationPort.toByte()
        p[ipHeader + 4] = (udpLength shr 8).toByte(); p[ipHeader + 5] = udpLength.toByte()
        payload.copyInto(p, ipHeader + 8, 0, payloadLength)
        // UDP checksum over the pseudo header.
        var pseudo = 0L
        for (i in src.indices step 2) pseudo += u16(src, i)
        for (i in dst.indices step 2) pseudo += u16(dst, i)
        pseudo += 17 + udpLength
        var sum = checksum(p, ipHeader, udpLength, pseudo)
        if (sum == 0) sum = 0xFFFF
        p[ipHeader + 6] = (sum shr 8).toByte(); p[ipHeader + 7] = sum.toByte()
        return p
    }

    /** One's complement checksum of [length] bytes from [offset], starting from [initial]. */
    fun checksum(b: ByteArray, offset: Int, length: Int, initial: Long): Int {
        var sum = initial
        var i = 0
        while (i + 1 < length) { sum += u16(b, offset + i); i += 2 }
        if (i < length) sum += (b[offset + i].toInt() and 0xFF) shl 8
        while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        return (sum.inv() and 0xFFFF).toInt()
    }

    private fun u16(b: ByteArray, at: Int) = ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)
}
