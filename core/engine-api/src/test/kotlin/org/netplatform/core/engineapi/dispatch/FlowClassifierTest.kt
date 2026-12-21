package org.netplatform.core.engineapi.dispatch

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowClassifierTest {
    private fun classify(p: ByteArray) = FlowClassifier.classify(Packets.info(p), p, p.size)
    private fun key(p: ByteArray) = (classify(p) as Classification.Flow).key

    @Test
    fun udpAndTcpPortsAreRead() {
        val k = key(Packets.udp("10.0.0.1", "10.0.0.2", 40000, 53))
        assertEquals(17, k.protocol)
        assertEquals(40000, k.sourcePort)
        assertEquals(53, k.destinationPort)
        assertEquals(InetAddress.getByName("10.0.0.2"), k.destination)
        val t = key(Packets.v4("10.0.0.1", "10.0.0.2", 6, 65535, 443))
        assertEquals(65535, t.sourcePort)
        assertEquals(443, t.destinationPort)
    }

    @Test
    fun otherProtocolsHaveNoPorts() {
        val k = key(Packets.v4("10.0.0.1", "10.0.0.2", 1, 7, 7, payloadSize = 8))
        assertEquals(0, k.sourcePort)
        assertEquals(0, k.destinationPort)
    }

    @Test
    fun theReverseOfAKeyIsTheKeyOfTheAnswer() {
        val out = key(Packets.udp("10.0.0.1", "10.0.0.2", 40000, 53))
        val back = key(Packets.udp("10.0.0.2", "10.0.0.1", 53, 40000))
        assertEquals(out.reversed(), back)
        assertEquals(out, out.reversed().reversed())
    }

    @Test
    fun fragmentsAreRecognisedAndNotGuessedAt() {
        assertTrue(classify(Packets.v4("10.0.0.1", "10.0.0.2", 17, 1, 2, flagsAndOffset = 0x2000)) is Classification.Fragment) // MF
        assertTrue(classify(Packets.v4("10.0.0.1", "10.0.0.2", 17, 1, 2, flagsAndOffset = 0x00B9)) is Classification.Fragment) // offset
        assertTrue(classify(Packets.v4("10.0.0.1", "10.0.0.2", 17, 1, 2, flagsAndOffset = 0x4000)) is Classification.Flow) // DF only
    }

    @Test
    fun aTcpOrUdpPacketTooShortForPortsIsMalformed() {
        val p = Packets.v4("10.0.0.1", "10.0.0.2", 1, 0, 0, payloadSize = 2)
        p[9] = 17 // claim UDP, but only 2 payload bytes
        assertTrue(classify(p) is Classification.Malformed)
    }

    @Test
    fun ipv6PortsAreReadOnlyWithoutExtensionHeaders() {
        val src = InetAddress.getByName("2001:db8::1").address
        val dst = InetAddress.getByName("2001:db8::2").address
        val k = key(Packets.v6(src, dst, 17, 1234, 5678))
        assertEquals(1234, k.sourcePort)
        assertEquals(5678, k.destinationPort)
        val ext = key(Packets.v6(src, dst, 0, 1234, 5678)) // hop-by-hop header first
        assertEquals(0, ext.sourcePort)
        assertEquals(0, ext.destinationPort)
    }
}
