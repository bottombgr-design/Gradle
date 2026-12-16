package org.netplatform.core.common


import java.net.InetAddress
import java.net.UnknownHostException

/** Strict syntax checks for IP address literals. Never performs a DNS lookup. */
object IpLiteral {
    private val ipv4 = Regex("""(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})""")
    private val ipv6Chars = Regex("""[0-9a-fA-F:.]+""")

    fun isIpv4(text: String): Boolean {
        val m = ipv4.matchEntire(text) ?: return false
        return m.groupValues.drop(1).all { it.length == 1 || !it.startsWith("0") } &&
            m.groupValues.drop(1).all { it.toInt() <= 255 }
    }

    fun isIpv6(text: String): Boolean {
        // Two colons at least, and only address characters: the JDK then parses it as a literal.
        if (text.count { it == ':' } < 2 || !ipv6Chars.matches(text)) return false
        return try {
            InetAddress.getByName(text)
            true
        } catch (_: UnknownHostException) {
            false
        }
    }

    fun isIp(text: String): Boolean = isIpv4(text) || isIpv6(text)
}
