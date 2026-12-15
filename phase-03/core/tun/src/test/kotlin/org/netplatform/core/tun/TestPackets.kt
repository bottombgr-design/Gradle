package org.netplatform.core.tun


internal object TestPackets {
    fun ipv4(src: IntArray, dst: IntArray, protocol: Int = 17, payload: Int = 8): ByteArray {
        val total = 20 + payload
        val b = ByteArray(total)
        b[0] = 0x45
        b[2] = (total shr 8).toByte()
        b[3] = total.toByte()
        b[8] = 64
        b[9] = protocol.toByte()
        for (i in 0..3) {
            b[12 + i] = src[i].toByte()
            b[16 + i] = dst[i].toByte()
        }
        return b
    }

    fun ipv6(nextHeader: Int = 17, payload: Int = 8): ByteArray {
        val b = ByteArray(40 + payload)
        b[0] = 0x60
        b[4] = (payload shr 8).toByte()
        b[5] = payload.toByte()
        b[6] = nextHeader.toByte()
        b[7] = 64
        b[23] = 1 // source ::1
        b[39] = 2 // destination ::2
        return b
    }

    val SRC = intArrayOf(198, 18, 0, 1)
    val DST = intArrayOf(198, 18, 0, 9)
}
