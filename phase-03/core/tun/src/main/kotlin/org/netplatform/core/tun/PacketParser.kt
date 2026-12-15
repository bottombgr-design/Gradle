package org.netplatform.core.tun


import java.net.InetAddress

data class PacketInfo(
    val version: Int,
    /** IPv4 protocol, or IPv6 next header. For IPv6 this may be an extension header. */
    val protocol: Int,
    val source: InetAddress,
    val destination: InetAddress,
    val totalLength: Int,
)

enum class InvalidReason { EMPTY, UNKNOWN_VERSION, TRUNCATED_HEADER, BAD_HEADER_LENGTH, LENGTH_MISMATCH }

sealed interface ParseResult {
    data class Valid(val info: PacketInfo) : ParseResult
    data class Invalid(val reason: InvalidReason) : ParseResult
}

/**
 * Validates the fixed IP header only. Header checksums are not verified, because the kernel
 * produces the packets read from the tunnel, and payloads are never inspected.
 */
object PacketParser {
    private const val IPV4_MIN_HEADER = 20
    private const val IPV6_HEADER = 40

    fun parse(buffer: ByteArray, length: Int): ParseResult {
        require(length in 0..buffer.size) { "length outside buffer" }
        if (length == 0) return ParseResult.Invalid(InvalidReason.EMPTY)
        return when (val version = (buffer[0].toInt() and 0xFF) ushr 4) {
            4 -> parseIpv4(buffer, length)
            6 -> parseIpv6(buffer, length)
            else -> {
                check(version != 4 && version != 6)
                ParseResult.Invalid(InvalidReason.UNKNOWN_VERSION)
            }
        }
    }

    private fun parseIpv4(b: ByteArray, length: Int): ParseResult {
        if (length < IPV4_MIN_HEADER) return ParseResult.Invalid(InvalidReason.TRUNCATED_HEADER)
        val headerLength = (b[0].toInt() and 0x0F) * 4
        if (headerLength < IPV4_MIN_HEADER) return ParseResult.Invalid(InvalidReason.BAD_HEADER_LENGTH)
        if (length < headerLength) return ParseResult.Invalid(InvalidReason.TRUNCATED_HEADER)
        val total = u16(b, 2)
        if (total < headerLength || total > length) return ParseResult.Invalid(InvalidReason.LENGTH_MISMATCH)
        return ParseResult.Valid(
            PacketInfo(4, b[9].toInt() and 0xFF, address(b, 12, 4), address(b, 16, 4), total),
        )
    }

    private fun parseIpv6(b: ByteArray, length: Int): ParseResult {
        if (length < IPV6_HEADER) return ParseResult.Invalid(InvalidReason.TRUNCATED_HEADER)
        val total = IPV6_HEADER + u16(b, 4)
        if (total > length) return ParseResult.Invalid(InvalidReason.LENGTH_MISMATCH)
        return ParseResult.Valid(
            PacketInfo(6, b[6].toInt() and 0xFF, address(b, 8, 16), address(b, 24, 16), total),
        )
    }

    private fun u16(b: ByteArray, offset: Int) =
        ((b[offset].toInt() and 0xFF) shl 8) or (b[offset + 1].toInt() and 0xFF)

    // Always called with a 4 or 16 byte literal, so this never performs a DNS lookup.
    private fun address(b: ByteArray, offset: Int, size: Int): InetAddress =
        InetAddress.getByAddress(b.copyOfRange(offset, offset + size))
}
