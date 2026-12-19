package org.netplatform.android

/** Builds and reads the small IPv4/UDP packets the engine tests exchange. */
object TestPackets {
    class Udp(val srcIp: String, val dstIp: String, val srcPort: Int, val dstPort: Int, val payload: ByteArray)

    private fun checksum(b: ByteArray, len: Int): Int {
        var sum = 0
        var i = 0
        while (i + 1 < len) {
            sum += ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
            i += 2
        }
        while (sum ushr 16 != 0) sum = (sum and 0xFFFF) + (sum ushr 16)
        return sum.inv() and 0xFFFF
    }

    private fun ip(text: String): IntArray = text.split('.').map { it.toInt() }.toIntArray()

    /** IPv4 + UDP with a valid header checksum and UDP checksum 0 (which IPv4 allows). */
    fun udp(srcIp: String, dstIp: String, srcPort: Int, dstPort: Int, payload: ByteArray): ByteArray {
        val p = ByteArray(28 + payload.size)
        p[0] = 0x45
        p[2] = (p.size shr 8).toByte(); p[3] = p.size.toByte()
        p[8] = 64; p[9] = 17
        ip(srcIp).forEachIndexed { i, v -> p[12 + i] = v.toByte() }
        ip(dstIp).forEachIndexed { i, v -> p[16 + i] = v.toByte() }
        val c = checksum(p, 20)
        p[10] = (c shr 8).toByte(); p[11] = c.toByte()
        p[20] = (srcPort shr 8).toByte(); p[21] = srcPort.toByte()
        p[22] = (dstPort shr 8).toByte(); p[23] = dstPort.toByte()
        val udpLen = 8 + payload.size
        p[24] = (udpLen shr 8).toByte(); p[25] = udpLen.toByte()
        payload.copyInto(p, 28)
        return p
    }

    /** Null unless [b] holds an IPv4 UDP packet. */
    fun parseUdp(b: ByteArray, length: Int): Udp? {
        if (length < 28 || (b[0].toInt() ushr 4) != 4 || b[9].toInt() != 17) return null
        val ihl = (b[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl + 8) return null
        fun u8(i: Int) = b[i].toInt() and 0xFF
        fun addr(o: Int) = "${u8(o)}.${u8(o + 1)}.${u8(o + 2)}.${u8(o + 3)}"
        val udpLen = (u8(ihl + 4) shl 8) or u8(ihl + 5)
        val end = minOf(length, ihl + udpLen)
        return Udp(
            addr(12), addr(16),
            (u8(ihl) shl 8) or u8(ihl + 1), (u8(ihl + 2) shl 8) or u8(ihl + 3),
            b.copyOfRange(ihl + 8, end),
        )
    }
}
