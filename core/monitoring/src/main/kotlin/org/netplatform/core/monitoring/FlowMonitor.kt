package org.netplatform.core.monitoring

import java.net.InetAddress
import java.util.concurrent.atomic.AtomicLong
import org.netplatform.core.engineapi.dispatch.FlowKey
import org.netplatform.core.engineapi.dispatch.FlowObserver
import org.netplatform.core.engineapi.dispatch.FlowOwnerResolver
import org.netplatform.core.engineapi.dispatch.PacketOutcome

data class LiveFlow(
    val protocol: Int,
    val destination: String,
    val destinationPort: Int,
    val uid: Int?,
    val attribution: Attribution,
    val hostname: String?,
    val startMillis: Long,
    val lastSeenMillis: Long,
    val bytesUp: Long,
    val bytesDown: Long,
    val engineId: String?,
    val rule: RuleKind,
)

data class MonitorStats(
    val enabled: Boolean,
    val level: MonitorLevel,
    val activeFlows: Int,
    /** Flows pushed out early because the active table was full. */
    val flowsEvicted: Long,
    val flowsRecorded: Long,
    val dnsRecorded: Long,
)

/**
 * Watches the metadata a [org.netplatform.core.engineapi.dispatch.Dispatcher] reports. It never
 * decides anything about routing and never sees more than IP and transport headers plus plain DNS
 * messages. It stores no payload and no source address.
 *
 * Disabling clears everything held in memory at once; stored records are kept until the person
 * deletes them or retention removes them. All limits are fixed, so memory use is bounded.
 */
class FlowMonitor(
    private val store: RecordStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idleMillis: Long = DEFAULT_IDLE_MILLIS,
    /**
     * Asked again for flows whose app was not found at their first packet (the system may not know a
     * new socket yet). At most [MAX_OWNER_RETRIES] more tries per flow, at least [OWNER_RETRY_MILLIS] apart.
     */
    private val owners: FlowOwnerResolver? = null,
) : FlowObserver {
    private class Active(
        val protocol: Int, val destination: InetAddress, val port: Int,
        var uid: Int?, var engineId: String?, var rule: RuleKind, val start: Long,
    ) {
        var lastSeen = start
        var bytesUp = 0L
        var bytesDown = 0L
        var packetsUp = 0L
        var packetsDown = 0L
        var forwarded = 0L
        var refused = 0L
        var lastRefusal: PacketOutcome? = null
        var ownerTries = 0
        var lastOwnerTry = 0L
    }

    private val lock = Any()
    private val active = LinkedHashMap<FlowKey, Active>(16, 0.75f, true)
    private val names = object : LinkedHashMap<InetAddress, Pair<String, Long>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<InetAddress, Pair<String, Long>>?) = size > MAX_NAMES
    }
    @Volatile private var enabled = false
    @Volatile private var level = MonitorLevel.NORMAL
    private val evicted = AtomicLong()
    private val flowsRecorded = AtomicLong()
    private val dnsRecorded = AtomicLong()

    fun setEnabled(on: Boolean) {
        enabled = on
        if (!on) synchronized(lock) { active.clear(); names.clear() }
    }

    /** Lets the owner reduce the monitoring work without touching the tunnel or its policy. */
    fun setLevel(newLevel: MonitorLevel) {
        level = newLevel
        synchronized(lock) { while (active.size > newLevel.maxActiveFlows) evictOldest() }
    }

    fun stats(): MonitorStats = MonitorStats(enabled, level, synchronized(lock) { active.size }, evicted.get(), flowsRecorded.get(), dnsRecorded.get())

    /** The flows that are open now, newest activity first. */
    fun liveFlows(limit: Int = 200): List<LiveFlow> = synchronized(lock) {
        active.entries.reversed().take(limit.coerceAtLeast(0)).map { (_, a) ->
            LiveFlow(a.protocol, a.destination.hostAddress.orEmpty(), a.port, a.uid, attributionOf(a.uid), hostnameFor(a.destination),
                a.start, a.lastSeen, a.bytesUp, a.bytesDown, a.engineId, a.rule)
        }
    }

    /** Moves flows that have been quiet for too long into the store. The owner calls this now and then. */
    fun sweep() {
        val now = clock()
        synchronized(lock) {
            val it = active.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                if (now - e.value.lastSeen > idleMillis) { it.remove(); finish(e.value) }
            }
            val nameIt = names.entries.iterator()
            while (nameIt.hasNext()) if (now - nameIt.next().value.second > NAME_TTL_MILLIS) nameIt.remove()
        }
    }

    /** Moves every open flow to the store, for example when the tunnel stops. */
    fun flush() = synchronized(lock) {
        for (a in active.values) finish(a)
        active.clear()
    }

    override fun onFlowDecided(key: FlowKey, uid: Int?, laneId: String?, byApp: Boolean) {
        if (!enabled) return
        synchronized(lock) {
            val a = active.getOrPut(key) { newActive(key) }
            a.uid = uid
            a.engineId = laneId
            a.rule = if (laneId == null) RuleKind.NONE else if (byApp) RuleKind.APP else RuleKind.DESTINATION
            trim()
        }
    }

    override fun onPacket(key: FlowKey, uplink: Boolean, outcome: PacketOutcome, packet: ByteArray, length: Int) {
        if (!enabled) return
        val now = clock()
        synchronized(lock) {
            val a = active.getOrPut(key) { newActive(key) }
            a.lastSeen = now
            if (uplink && a.uid == null) retryOwner(key, a, now)
            if (uplink) { a.bytesUp += length; a.packetsUp++ } else { a.bytesDown += length; a.packetsDown++ }
            if (outcome == PacketOutcome.FORWARDED) a.forwarded++ else { a.refused++; a.lastRefusal = outcome }
            trim()
            if (level.parseDns && key.protocol == UDP && key.destinationPort == DNS_PORT) readDns(uplink, packet, length, a, now)
        }
    }

    private fun retryOwner(key: FlowKey, a: Active, now: Long) {
        val resolver = owners ?: return
        if (a.ownerTries >= MAX_OWNER_RETRIES || now - a.lastOwnerTry < OWNER_RETRY_MILLIS) return
        a.ownerTries++
        a.lastOwnerTry = now
        a.uid = try { resolver.ownerUid(key) } catch (_: RuntimeException) { null }
    }

    private fun readDns(uplink: Boolean, packet: ByteArray, length: Int, a: Active, now: Long) {
        val headerLength = if ((packet[0].toInt() shr 4) == 6) 40 else (packet[0].toInt() and 0x0F) * 4
        val offset = headerLength + 8
        if (length <= offset || length > packet.size) return
        when (val m = DnsParser.parse(packet, offset, length)) {
            is DnsMessage.Query -> if (uplink) {
                dnsRecorded.incrementAndGet()
                store.addDns(DnsRecord(now, a.uid, attributionOf(a.uid), m.name, m.type))
            }
            is DnsMessage.Response -> if (!uplink && m.rcode == 0) {
                for (raw in m.addresses) {
                    val address = try { InetAddress.getByAddress(raw) } catch (_: Exception) { continue }
                    names[address] = m.name to now
                }
            }
            null -> Unit
        }
    }

    private fun newActive(key: FlowKey) = Active(key.protocol, key.destination, key.destinationPort, null, null, RuleKind.NONE, clock())

    private fun attributionOf(uid: Int?) = if (uid == null) Attribution.UNKNOWN else Attribution.CONFIRMED

    private fun hostnameFor(destination: InetAddress): String? = names[destination]?.first

    private fun trim() { while (active.size > level.maxActiveFlows) evictOldest() }

    private fun evictOldest() {
        val it = active.entries.iterator()
        if (!it.hasNext()) return
        val e = it.next()
        it.remove()
        evicted.incrementAndGet()
        finish(e.value)
    }

    private fun finish(a: Active) {
        val result = when {
            a.refused == 0L -> FlowResult.FORWARDED
            a.forwarded > 0 -> FlowResult.PARTIAL
            a.lastRefusal == PacketOutcome.NO_ROUTE -> FlowResult.REFUSED_NO_ROUTE
            a.lastRefusal == PacketOutcome.OWNER_UNKNOWN -> FlowResult.REFUSED_OWNER_UNKNOWN
            else -> FlowResult.REFUSED_ENGINE_FAILED
        }
        flowsRecorded.incrementAndGet()
        store.addFlow(
            FlowRecord(
                a.protocol, a.destination.hostAddress.orEmpty(), a.port, a.uid, attributionOf(a.uid), hostnameFor(a.destination),
                a.start, a.lastSeen, a.bytesUp, a.bytesDown, a.packetsUp, a.packetsDown, a.engineId, a.rule, result,
            ),
        )
    }

    companion object {
        private const val UDP = 17
        private const val DNS_PORT = 53
        const val DEFAULT_IDLE_MILLIS = 30_000L
        const val MAX_OWNER_RETRIES = 3
        const val OWNER_RETRY_MILLIS = 200L
        private const val MAX_NAMES = 2048
        private const val NAME_TTL_MILLIS = 10L * 60 * 1000
    }
}
