package org.netplatform.core.monitoring

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsParserTest {
    private fun parse(m: ByteArray) = DnsParser.parse(m, 0, m.size)

    @Test fun readsAQuery() {
        assertEquals(DnsMessage.Query("example.org", 1), parse(Fx.dnsQuery("example.org")))
    }

    @Test fun readsAnAnswerThatUsesACompressionPointer() {
        val r = parse(Fx.dnsResponse("example.org", byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34))) as DnsMessage.Response
        assertEquals("example.org", r.name)
        assertEquals(0, r.rcode)
        assertEquals(1, r.addresses.size)
        assertArrayEquals(byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34), r.addresses[0])
    }

    @Test fun anErrorResponseHasNoAddresses() {
        val r = parse(Fx.dnsResponse("nope.example", ByteArray(4), rcode = 3)) as DnsMessage.Response
        assertEquals(3, r.rcode)
        assertTrue(r.addresses.isEmpty())
    }

    @Test fun refusesShortOrTruncatedMessages() {
        assertNull(parse(ByteArray(5)))
        val q = Fx.dnsQuery("example.org")
        assertNull(DnsParser.parse(q, 0, q.size - 6))
    }

    @Test fun refusesPointerLoopsAndForwardPointers() {
        val loop = byteArrayOf(0, 1, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0xC0.toByte(), 12, 0, 1, 0, 1)
        assertNull(parse(loop))
        val forward = byteArrayOf(0, 1, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0xC0.toByte(), 40, 0, 1, 0, 1)
        assertNull(parse(forward))
    }

    @Test fun refusesNamesWithOddCharacters() {
        val bad = byteArrayOf(0, 1, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 3, '<'.code.toByte(), 'a'.code.toByte(), '>'.code.toByte(), 0, 0, 1, 0, 1)
        assertNull(parse(bad))
    }

    @Test fun refusesMoreThanOneQuestion() {
        val m = Fx.dnsQuery("example.org").also { it[5] = 2 }
        assertNull(parse(m))
    }
}
