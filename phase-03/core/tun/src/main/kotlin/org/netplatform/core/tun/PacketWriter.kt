package org.netplatform.core.tun


import java.io.IOException
import java.io.OutputStream

sealed interface WriteResult {
    data object Written : WriteResult
    data class Rejected(val reason: InvalidReason) : WriteResult
    data class Failed(val error: IOException) : WriteResult
}

/** Writes whole packets to the tunnel. A packet that fails validation is never written. */
class PacketWriter(private val output: OutputStream) {
    private val lock = Any()

    fun write(packet: ByteArray, length: Int = packet.size): WriteResult {
        val parsed = PacketParser.parse(packet, length)
        if (parsed is ParseResult.Invalid) return WriteResult.Rejected(parsed.reason)
        return synchronized(lock) {
            try {
                output.write(packet, 0, length)
                output.flush()
                WriteResult.Written
            } catch (e: IOException) {
                WriteResult.Failed(e)
            }
        }
    }
}
