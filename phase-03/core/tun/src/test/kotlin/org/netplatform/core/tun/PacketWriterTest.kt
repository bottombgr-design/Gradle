package org.netplatform.core.tun


import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketWriterTest {
    @Test
    fun validPacketIsWrittenWhole() {
        val out = ByteArrayOutputStream()
        val p = TestPackets.ipv4(TestPackets.SRC, TestPackets.DST)
        assertEquals(WriteResult.Written, PacketWriter(out).write(p))
        assertArrayEquals(p, out.toByteArray())
    }

    @Test
    fun invalidPacketIsRejectedAndNothingIsWritten() {
        val out = ByteArrayOutputStream()
        val result = PacketWriter(out).write(ByteArray(10) { 0x70 })
        assertEquals(WriteResult.Rejected(InvalidReason.UNKNOWN_VERSION), result)
        assertEquals(0, out.size())
    }

    @Test
    fun ioErrorIsReportedNotThrown() {
        val broken = object : OutputStream() {
            override fun write(b: Int) = throw IOException("down")
        }
        val result = PacketWriter(broken).write(TestPackets.ipv6())
        assertTrue(result is WriteResult.Failed)
    }
}
