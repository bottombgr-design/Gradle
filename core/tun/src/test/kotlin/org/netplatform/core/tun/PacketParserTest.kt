package org.netplatform.core.tun


import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PacketParserTest {
    private fun invalid(b: ByteArray, length: Int = b.size) =
        (PacketParser.parse(b, length) as ParseResult.Invalid).reason

    @Test
    fun validIpv4() {
        val p = TestPackets.ipv4(TestPackets.SRC, TestPackets.DST, protocol = 6, payload = 12)
        val info = (PacketParser.parse(p, p.size) as ParseResult.Valid).info
        assertEquals(4, info.version)
        assertEquals(6, info.protocol)
        assertEquals(32, info.totalLength)
        assertEquals(InetAddress.getByName("198.18.0.1"), info.source)
        assertEquals(InetAddress.getByName("198.18.0.9"), info.destination)
    }

    @Test
    fun validIpv6() {
        val p = TestPackets.ipv6(nextHeader = 58, payload = 16)
        val info = (PacketParser.parse(p, p.size) as ParseResult.Valid).info
        assertEquals(6, info.version)
        assertEquals(58, info.protocol)
        assertEquals(56, info.totalLength)
        assertEquals(InetAddress.getByName("::1"), info.source)
        assertEquals(InetAddress.getByName("::2"), info.destination)
    }

    @Test
    fun trailingBytesBeyondTotalLengthAreIgnored() {
        val p = TestPackets.ipv4(TestPackets.SRC, TestPackets.DST).copyOf(60)
        assertEquals(28, (PacketParser.parse(p, 60) as ParseResult.Valid).info.totalLength)
    }

    @Test
    fun emptyAndUnknownVersion() {
        assertEquals(InvalidReason.EMPTY, invalid(ByteArray(4), 0))
        assertEquals(InvalidReason.UNKNOWN_VERSION, invalid(ByteArray(40).also { it[0] = 0x50 }))
    }

    @Test
    fun truncatedHeaders() {
        assertEquals(InvalidReason.TRUNCATED_HEADER, invalid(byteArrayOf(0x45, 0, 0, 20), 4))
        assertEquals(InvalidReason.TRUNCATED_HEADER, invalid(ByteArray(39).also { it[0] = 0x60 }))
        // Header length says 24 bytes but only 20 were read.
        val p = TestPackets.ipv4(TestPackets.SRC, TestPackets.DST).also { it[0] = 0x46 }
        assertEquals(InvalidReason.TRUNCATED_HEADER, invalid(p, 20))
    }

    @Test
    fun badHeaderLength() {
        val p = TestPackets.ipv4(TestPackets.SRC, TestPackets.DST).also { it[0] = 0x44 }
        assertEquals(InvalidReason.BAD_HEADER_LENGTH, invalid(p))
    }

    @Test
    fun lengthMismatch() {
        val p = TestPackets.ipv4(TestPackets.SRC, TestPackets.DST, payload = 8)
        assertEquals(InvalidReason.LENGTH_MISMATCH, invalid(p, p.size - 1))
        val tooSmall = p.copyOf().also { it[3] = 10 }
        assertEquals(InvalidReason.LENGTH_MISMATCH, invalid(tooSmall))
        val v6 = TestPackets.ipv6(payload = 8)
        assertEquals(InvalidReason.LENGTH_MISMATCH, invalid(v6, v6.size - 1))
    }

    @Test
    fun lengthOutsideBufferIsAProgrammingError() {
        assertThrows(IllegalArgumentException::class.java) { PacketParser.parse(ByteArray(4), 5) }
    }
}
