package org.netplatform.core.monitoring

import java.net.InetAddress

enum class Redaction {
    /** Records as stored. */
    NONE,
    /** IPv4 addresses end in .0 (a /24), IPv6 keeps the first 48 bits, hostnames and DNS names are dropped. */
    REDUCED,
}

/** Builds text exports. Export only happens when the person asks for it; nothing here writes files. */
object RecordExporter {
    private const val FLOW_HEADER =
        "start_ms,end_ms,protocol,destination,port,hostname,uid,attribution,engine,rule,result,bytes_up,bytes_down,packets_up,packets_down"

    fun flowsCsv(records: List<FlowRecord>, redaction: Redaction): String {
        val sb = StringBuilder(FLOW_HEADER).append('\n')
        for (r in records) {
            sb.append(r.startMillis).append(',').append(r.endMillis).append(',')
                .append(r.protocol).append(',')
                .append(cell(if (redaction == Redaction.NONE) r.destination else reduce(r.destination))).append(',')
                .append(r.destinationPort).append(',')
                .append(cell(if (redaction == Redaction.NONE) r.hostname.orEmpty() else "")).append(',')
                .append(r.uid?.toString().orEmpty()).append(',')
                .append(r.attribution).append(',')
                .append(cell(r.engineId.orEmpty())).append(',')
                .append(r.rule).append(',').append(r.result).append(',')
                .append(r.bytesUp).append(',').append(r.bytesDown).append(',')
                .append(r.packetsUp).append(',').append(r.packetsDown).append('\n')
        }
        return sb.toString()
    }

    fun dnsCsv(records: List<DnsRecord>, redaction: Redaction): String {
        val sb = StringBuilder("time_ms,uid,attribution,name,type\n")
        for (r in records) {
            sb.append(r.timeMillis).append(',').append(r.uid?.toString().orEmpty()).append(',').append(r.attribution).append(',')
                .append(cell(if (redaction == Redaction.NONE) r.name else "")).append(',').append(r.queryType).append('\n')
        }
        return sb.toString()
    }

    /** Quotes the cell and neutralises a leading character a spreadsheet would run as a formula. */
    internal fun cell(value: String): String {
        if (value.isEmpty()) return ""
        val safe = if (value[0] in "=+-@\t\r") "'$value" else value
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    internal fun reduce(address: String): String {
        // Literal addresses only, so this can never trigger a name lookup.
        if (address.isEmpty() || address.any { !(it.isDigit() || it == '.' || it == ':' || it in 'a'..'f' || it in 'A'..'F') }) return ""
        val bytes = try { InetAddress.getByName(address).address } catch (_: Exception) { return "" }
        return if (bytes.size == 4) "${bytes[0].toInt() and 0xFF}.${bytes[1].toInt() and 0xFF}.${bytes[2].toInt() and 0xFF}.0"
        else (0 until 3).joinToString(":") { "%x".format(((bytes[it * 2].toInt() and 0xFF) shl 8) or (bytes[it * 2 + 1].toInt() and 0xFF)) } + "::"
    }
}
