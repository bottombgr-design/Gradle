package org.netplatform.core.monitoring

/** What a plain DNS message tells the monitor. Only names, types and answer addresses are read. */
sealed interface DnsMessage {
    data class Query(val name: String, val type: Int) : DnsMessage
    data class Response(val name: String, val rcode: Int, val addresses: List<ByteArray>) : DnsMessage
}

/**
 * Reads the question and the A/AAAA answers of a plain (unencrypted) DNS message. It is strict:
 * anything odd gives null. Names are limited to letters, digits, '-', '_' and '.' so that a hostile
 * message cannot put control characters or markup into the records.
 */
object DnsParser {
    private const val MAX_ANSWERS = 32
    private const val MAX_NAME = 253

    fun parse(message: ByteArray, offset: Int, end: Int): DnsMessage? {
        if (offset < 0 || end > message.size || end - offset < 12) return null
        fun u16(at: Int) = ((message[at].toInt() and 0xFF) shl 8) or (message[at + 1].toInt() and 0xFF)
        val flags = u16(offset + 2)
        val isResponse = flags and 0x8000 != 0
        val questions = u16(offset + 4)
        val answers = u16(offset + 6)
        if (questions != 1) return null
        val (name, afterName) = readName(message, offset, offset + 12, end) ?: return null
        if (afterName + 4 > end) return null
        val type = u16(afterName)
        if (!isResponse) return DnsMessage.Query(name, type)
        val addresses = mutableListOf<ByteArray>()
        var at = afterName + 4
        var i = 0
        while (i < answers.coerceAtMost(MAX_ANSWERS) && at < end) {
            val (_, afterRrName) = readName(message, offset, at, end, keep = false) ?: break
            if (afterRrName + 10 > end) break
            val rrType = u16(afterRrName)
            val rdLength = u16(afterRrName + 8)
            val data = afterRrName + 10
            if (data + rdLength > end) break
            if ((rrType == 1 && rdLength == 4) || (rrType == 28 && rdLength == 16)) {
                addresses += message.copyOfRange(data, data + rdLength)
            }
            at = data + rdLength
            i++
        }
        return DnsMessage.Response(name, flags and 0x0F, addresses)
    }

    /** Returns the name and the position after it in the message, or null. Pointers must go backwards. */
    private fun readName(m: ByteArray, base: Int, start: Int, end: Int, keep: Boolean = true): Pair<String, Int>? {
        val sb = StringBuilder()
        var at = start
        var after = -1
        var hops = 0
        while (true) {
            if (at >= end) return null
            val len = m[at].toInt() and 0xFF
            when {
                len == 0 -> {
                    if (after < 0) after = at + 1
                    return (if (keep) sb.toString().trimEnd('.') else "") to after
                }
                len and 0xC0 == 0xC0 -> {
                    if (at + 1 >= end) return null
                    val target = base + (((len and 0x3F) shl 8) or (m[at + 1].toInt() and 0xFF))
                    if (target >= at || ++hops > 8) return null
                    if (after < 0) after = at + 2
                    at = target
                }
                len and 0xC0 != 0 || len > 63 -> return null
                else -> {
                    if (at + 1 + len > end) return null
                    if (keep) {
                        for (k in 1..len) {
                            val c = (m[at + k].toInt() and 0xFF).toChar()
                            if (!(c.isLetterOrDigit() && c.code < 128 || c == '-' || c == '_')) return null
                            sb.append(c)
                        }
                        sb.append('.')
                        if (sb.length > MAX_NAME + 1) return null
                    }
                    at += 1 + len
                }
            }
        }
    }
}
