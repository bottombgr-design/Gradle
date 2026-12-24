package org.netplatform.core.monitoring

import java.net.InetAddress
import org.netplatform.core.engineapi.dispatch.FlowKey

internal object Fx {
    fun addr(text: String): InetAddress = InetAddress.getByName(text) // literals only in tests
    fun key(dst: String = "93.184.216.34", dport: Int = 443, protocol: Int = 6, sport: Int = 40000) =
        FlowKey(protocol, addr("10.0.0.2"), sport, addr(dst), dport)

    private fun name(n: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        for (label in n.split('.')) { out.write(label.length); out.write(label.toByteArray(Charsets.US_ASCII)) }
        out.write(0)
        return out.toByteArray()
    }

    fun dnsQuery(n: String, type: Int = 1, id: Int = 0x1234): ByteArray =
        byteArrayOf((id shr 8).toByte(), id.toByte(), 1, 0, 0, 1, 0, 0, 0, 0, 0, 0) + name(n) + byteArrayOf(0, type.toByte(), 0, 1)

    /** A response with one A answer that uses a compression pointer back to the question name. */
    fun dnsResponse(n: String, ip: ByteArray, rcode: Int = 0): ByteArray {
        val q = name(n)
        val head = byteArrayOf(0x12, 0x34, 0x81.toByte(), rcode.toByte(), 0, 1, 0, if (rcode == 0) 1 else 0, 0, 0, 0, 0)
        val question = q + byteArrayOf(0, 1, 0, 1)
        val answer = if (rcode == 0) byteArrayOf(0xC0.toByte(), 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, ip.size.toByte()) + ip else ByteArray(0)
        return head + question + answer
    }

    /** IPv4 + UDP packet carrying [payload]. */
    fun udp(src: String, dst: String, sport: Int, dport: Int, payload: ByteArray): ByteArray {
        val total = 20 + 8 + payload.size
        val p = ByteArray(total)
        p[0] = 0x45; p[2] = (total shr 8).toByte(); p[3] = total.toByte(); p[8] = 64; p[9] = 17
        addr(src).address.copyInto(p, 12); addr(dst).address.copyInto(p, 16)
        p[20] = (sport shr 8).toByte(); p[21] = sport.toByte(); p[22] = (dport shr 8).toByte(); p[23] = dport.toByte()
        val ulen = 8 + payload.size
        p[24] = (ulen shr 8).toByte(); p[25] = ulen.toByte()
        payload.copyInto(p, 28)
        return p
    }
}
