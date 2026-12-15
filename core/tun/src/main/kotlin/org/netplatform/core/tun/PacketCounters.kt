package org.netplatform.core.tun


import java.util.concurrent.atomic.AtomicLong

data class TunCounters(
    val validPackets: Long,
    val validBytes: Long,
    val invalidPackets: Long,
    val ipv4Packets: Long,
    val ipv6Packets: Long,
)

/** Thread-safe counters. A snapshot is not atomic across fields; that is fine for display. */
class PacketCounters {
    private val valid = AtomicLong()
    private val bytes = AtomicLong()
    private val invalid = AtomicLong()
    private val v4 = AtomicLong()
    private val v6 = AtomicLong()

    fun recordValid(info: PacketInfo) {
        valid.incrementAndGet()
        bytes.addAndGet(info.totalLength.toLong())
        if (info.version == 4) v4.incrementAndGet() else v6.incrementAndGet()
    }

    fun recordInvalid() {
        invalid.incrementAndGet()
    }

    fun snapshot() = TunCounters(valid.get(), bytes.get(), invalid.get(), v4.get(), v6.get())
}
