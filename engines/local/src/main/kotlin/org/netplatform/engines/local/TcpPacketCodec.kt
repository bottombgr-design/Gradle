package org.netplatform.engines.local

import java.net.InetAddress
import org.netplatform.core.tun.PacketParser
import org.netplatform.core.tun.ParseResult

/** One TCP segment cut out of an IP packet. Sequence and acknowledgement numbers are unsigned 32 bit values in a Long. */
internal class TcpSegment(
    val source: InetAddress,
    val sourcePort: Int,
    val destination: InetAddress,
    val destinationPort: Int,
    val seq: Long,
    val ack: Long,
    val flags: Int,
    val window: Int,
    /** The MSS option, if the segment carried one. */
    val mss: Int?,
    val payloadOffset: Int,
    val payloadLength: Int,
) {
    val syn get() = flags and TcpFlags.SYN != 0
    val ackFlag get() = flags and TcpFlags.ACK != 0
    val fin get() = flags and TcpFlags.FIN != 0
    val rst get() = flags and TcpFlags.RST != 0
}

internal object TcpFlags {
    const val FIN = 0x01
    const val SYN = 0x02
    const val RST = 0x04
    const val PSH = 0x08
    const val ACK = 0x10
}

/** Reads and builds IPv4/IPv6 TCP packets. Fragments and IPv6 extension headers are refused. */
internal object TcpPacketCodec {
    fun parse(packet: ByteArray, length: Int): TcpSegment? {
        val info = (PacketParser.parse(packet, length) as? ParseResult.Valid)?.info ?: return null
        if (info.protocol != 6) return null
        val ipHeader: Int
        if (info.version == 4) {
            if ((u16(packet, 6) and 0x3FFF) != 0) return null
            ipHeader = (packet[0].toInt() and 0x0F) * 4
        } else {
            ipHeader = 40
        }
        if (info.totalLength < ipHeader + 20) return null
        val tcpHeader = ((packet[ipHeader + 12].toInt() and 0xF0) shr 4) * 4
        if (tcpHeader < 20 || ipHeader + tcpHeader > info.totalLength) return null
        var mss: Int? = null
        var i = ipHeader + 20
        val optionsEnd = ipHeader + tcpHeader
        while (i < optionsEnd) {
            val kind = packet[i].toInt() and 0xFF
            if (kind == 0) break
            if (kind == 1) { i++; continue }
            if (i + 1 >= optionsEnd) break
            val len = packet[i + 1].toInt() and 0xFF
            if (len < 2 || i + len > optionsEnd) break
            if (kind == 2 && len == 4) mss = u16(packet, i + 2)
            i += len
        }
        return TcpSegment(
            info.source, u16(packet, ipHeader), info.destination, u16(packet, ipHeader + 2),
            u32(packet, ipHeader + 4), u32(packet, ipHeader + 8), packet[ipHeader + 13].toInt() and 0x3F,
            u16(packet, ipHeader + 14), mss, ipHeader + tcpHeader, info.totalLength - ipHeader - tcpHeader,
        )
    }

    /** Builds a segment from [source] to [destination]. A SYN carries an MSS option of [mssOption]. */
    fun build(
        source: InetAddress, sourcePort: Int, destination: InetAddress, destinationPort: Int,
        seq: Long, ack: Long, flags: Int, window: Int,
        payload: ByteArray = EMPTY, payloadOffset: Int = 0, payloadLength: Int = 0, mssOption: Int? = null,
    ): ByteArray {
        val v6 = source.address.size == 16
        val ipHeader = if (v6) 40 else 20
        val options = if (mssOption != null) 4 else 0
        val tcpLength = 20 + options + payloadLength
        val p = ByteArray(ipHeader + tcpLength)
        val src = source.address
        val dst = destination.address
        if (v6) {
            p[0] = 0x60
            p[4] = (tcpLength shr 8).toByte(); p[5] = tcpLength.toByte()
            p[6] = 6; p[7] = 64
            src.copyInto(p, 8); dst.copyInto(p, 24)
        } else {
            p[0] = 0x45
            p[2] = (p.size shr 8).toByte(); p[3] = p.size.toByte()
            p[6] = 0x40
            p[8] = 64; p[9] = 6
            src.copyInto(p, 12); dst.copyInto(p, 16)
            val sum = UdpPacketCodec.checksum(p, 0, 20, 0)
            p[10] = (sum shr 8).toByte(); p[11] = sum.toByte()
        }
        val t = ipHeader
        p[t] = (sourcePort shr 8).toByte(); p[t + 1] = sourcePort.toByte()
        p[t + 2] = (destinationPort shr 8).toByte(); p[t + 3] = destinationPort.toByte()
        put32(p, t + 4, seq); put32(p, t + 8, ack)
        p[t + 12] = (((20 + options) / 4) shl 4).toByte()
        p[t + 13] = flags.toByte()
        p[t + 14] = (window shr 8).toByte(); p[t + 15] = window.toByte()
        if (mssOption != null) { p[t + 20] = 2; p[t + 21] = 4; p[t + 22] = (mssOption shr 8).toByte(); p[t + 23] = mssOption.toByte() }
        payload.copyInto(p, t + 20 + options, payloadOffset, payloadOffset + payloadLength)
        var pseudo = 0L
        for (i in src.indices step 2) pseudo += u16(src, i)
        for (i in dst.indices step 2) pseudo += u16(dst, i)
        pseudo += 6 + tcpLength
        val sum = UdpPacketCodec.checksum(p, t, tcpLength, pseudo)
        p[t + 16] = (sum shr 8).toByte(); p[t + 17] = sum.toByte()
        return p
    }

    private val EMPTY = ByteArray(0)
    private fun u16(b: ByteArray, at: Int) = ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)
    private fun u32(b: ByteArray, at: Int) =
        ((b[at].toLong() and 0xFF) shl 24) or ((b[at + 1].toLong() and 0xFF) shl 16) or ((b[at + 2].toLong() and 0xFF) shl 8) or (b[at + 3].toLong() and 0xFF)
    private fun put32(b: ByteArray, at: Int, v: Long) {
        b[at] = (v shr 24).toByte(); b[at + 1] = (v shr 16).toByte(); b[at + 2] = (v shr 8).toByte(); b[at + 3] = v.toByte()
    }
}
