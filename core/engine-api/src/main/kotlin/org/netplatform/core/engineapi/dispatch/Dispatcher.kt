package org.netplatform.core.engineapi.dispatch

import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import org.netplatform.core.engineapi.IpPacketPort
import org.netplatform.core.tun.PacketInfo
import org.netplatform.core.tun.PacketParser
import org.netplatform.core.tun.PacketSink
import org.netplatform.core.tun.PacketWriter
import org.netplatform.core.tun.ParseResult
import org.netplatform.core.tun.WriteResult

/** Finds the app that opened a flow. Null when it cannot be found (then only destination rules apply). */
fun interface FlowOwnerResolver {
    fun ownerUid(key: FlowKey): Int?
}

data class LaneCounters(
    val uplinkPackets: Long,
    /** The engine refused the packet (its queue was full or it was closed). */
    val uplinkRefusedByEngine: Long,
    /** The engine had failed, so the packet was refused. It was not sent anywhere else. */
    val uplinkRefusedEngineFailed: Long,
    val downlinkPackets: Long,
    /** Not a valid packet, or did not fit the buffer. */
    val downlinkInvalid: Long,
    /** An answer that does not belong to any flow given to this engine. */
    val downlinkUnmapped: Long,
    val failed: Boolean,
)

data class DispatcherCounters(
    val lanes: Map<String, LaneCounters>,
    val noRoute: Long,
    val fragments: Long,
    val malformed: Long,
    /** TCP or UDP packets refused because app rules exist and the app that owns the flow could not be found. */
    val ownerUnknown: Long,
    val flows: Int,
    val flowEvictions: Long,
)

/**
 * Runs several engines behind one tunnel. Each engine is a lane with its own port and its own
 * downlink thread; all lanes write to the one tunnel.
 *
 * Rules that this class keeps:
 *  - A flow is given to one engine when its first packet arrives and stays there.
 *  - A packet that no rule routes, that belongs to a failed engine, that its engine refuses, or
 *    whose app cannot be found while app rules exist (TCP and UDP), is dropped and counted. Nothing is ever sent around the engines.
 *  - A failed engine stops only its own lane. The other lanes keep running; [onLaneFailure]
 *    reports it once, and the owner decides what to do about the tunnel.
 *  - An answer from an engine is written to the tunnel only if it belongs to a flow given to that
 *    engine, so an engine cannot inject traffic into another engine's flows.
 *  - Memory is bounded: the engines' ports are bounded and the flow table has a size limit.
 */
class Dispatcher(
    lanePorts: Map<String, IpPacketPort>,
    output: OutputStream,
    private val policy: RoutePolicy,
    private val owners: FlowOwnerResolver = FlowOwnerResolver { null },
    private val onLaneFailure: (laneId: String, error: Throwable) -> Unit,
    maxFlows: Int = DEFAULT_MAX_FLOWS,
    idleMillis: Long = DEFAULT_IDLE_MILLIS,
    private val clock: () -> Long = System::currentTimeMillis,
    private val bufferSize: Int = DEFAULT_BUFFER_SIZE,
    private val pollMillis: Long = POLL_MILLIS,
    @Volatile var observer: FlowObserver? = null,
) {
    private class Lane(val id: String, val port: IpPacketPort) {
        val failed = AtomicBoolean(false)
        val uplinkPackets = AtomicLong()
        val uplinkRefused = AtomicLong()
        val uplinkFailedRefused = AtomicLong()
        val downlinkPackets = AtomicLong()
        val downlinkInvalid = AtomicLong()
        val downlinkUnmapped = AtomicLong()
        lateinit var thread: Thread
    }

    init {
        require(lanePorts.isNotEmpty()) { "A dispatcher needs at least one engine" }
    }

    private val lanes: Map<String, Lane> = lanePorts.mapValues { (id, port) -> Lane(id, port) }
    private val writer = PacketWriter(output)
    private val table = FlowTable(maxFlows, idleMillis)
    private val tableLock = Any()
    private val stopRequested = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val noRoute = AtomicLong()
    private val fragments = AtomicLong()
    private val malformed = AtomicLong()
    private val ownerUnknown = AtomicLong()

    /** Give this to the tunnel reader. It never blocks. */
    val uplink: PacketSink = PacketSink { info, buffer, length -> dispatch(info, buffer, length) }

    fun start() {
        check(started.compareAndSet(false, true)) { "Dispatcher already started" }
        for (lane in lanes.values) {
            lane.thread = Thread({ downlinkLoop(lane) }, "dispatch-down-${lane.id.take(16)}").apply { isDaemon = true }
            lane.thread.start()
        }
    }

    /** Idempotent. Returns false if a downlink thread is still running after [timeoutMillis]. */
    fun stop(timeoutMillis: Long = STOP_TIMEOUT_MILLIS): Boolean {
        stopRequested.set(true)
        if (!started.get()) return true
        val end = System.currentTimeMillis() + timeoutMillis
        var clean = true
        for (lane in lanes.values) {
            if (Thread.currentThread() === lane.thread) continue
            try {
                lane.thread.join((end - System.currentTimeMillis()).coerceAtLeast(1))
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            if (lane.thread.isAlive) clean = false
        }
        return clean
    }

    fun laneFailed(laneId: String): Boolean = lanes[laneId]?.failed?.get() ?: false

    fun counters(): DispatcherCounters {
        val (flows, evictions) = synchronized(tableLock) { table.size to table.evictions }
        return DispatcherCounters(
            lanes.mapValues { (_, l) ->
                LaneCounters(
                    l.uplinkPackets.get(), l.uplinkRefused.get(), l.uplinkFailedRefused.get(),
                    l.downlinkPackets.get(), l.downlinkInvalid.get(), l.downlinkUnmapped.get(), l.failed.get(),
                )
            },
            noRoute.get(), fragments.get(), malformed.get(), ownerUnknown.get(), flows, evictions,
        )
    }

    private fun dispatch(info: PacketInfo, buffer: ByteArray, length: Int) {
        if (stopRequested.get()) return
        val key = when (val c = FlowClassifier.classify(info, buffer, length)) {
            is Classification.Flow -> c.key
            Classification.Fragment -> { fragments.incrementAndGet(); return }
            Classification.Malformed -> { malformed.incrementAndGet(); return }
        }
        val now = clock()
        val lane = synchronized(tableLock) {
            table.lookup(key, now)?.let { lanes[it] }
        } ?: decideNewFlow(key, now, buffer, length) ?: return
        if (lane.failed.get()) {
            lane.uplinkFailedRefused.incrementAndGet()
            observe(key, true, PacketOutcome.ENGINE_FAILED, buffer, length)
            return
        }
        if (lane.port.send(buffer, length)) {
            lane.uplinkPackets.incrementAndGet()
            observe(key, true, PacketOutcome.FORWARDED, buffer, length)
        } else {
            lane.uplinkRefused.incrementAndGet()
            observe(key, true, PacketOutcome.ENGINE_REFUSED, buffer, length)
        }
    }

    /** Monitoring must never affect forwarding: anything the observer throws is swallowed. */
    private inline fun observe(block: (FlowObserver) -> Unit) {
        val o = observer ?: return
        try { block(o) } catch (_: Exception) { }
    }

    private fun observe(key: FlowKey, uplink: Boolean, outcome: PacketOutcome, buffer: ByteArray, length: Int) =
        observe { it.onPacket(key, uplink, outcome, buffer, length) }

    private fun decideNewFlow(key: FlowKey, now: Long, buffer: ByteArray, length: Int): Lane? {
        // The app is looked up when app rules need it, or when monitoring wants to attribute the flow.
        val uid = if (policy.hasAppRules || observer != null) owners.ownerUid(key) else null
        if (policy.hasAppRules && uid == null && (key.protocol == TCP || key.protocol == UDP)) {
            // The app decides the engine, and the app is not known (yet). Falling back to the
            // destination rule would put the flow on the wrong engine for good, so the packet is
            // refused and the flow is not remembered; a retransmission is looked up again.
            ownerUnknown.incrementAndGet()
            observe(key, true, PacketOutcome.OWNER_UNKNOWN, buffer, length)
            return null
        }
        val decision = policy.decide(uid, key.destination)
        val lane = (decision as? RouteDecision.ToEngine)?.let { lanes[it.engineId] }
        if (lane == null) {
            noRoute.incrementAndGet()
            observe { it.onFlowDecided(key, uid, null, false) }
            observe(key, true, PacketOutcome.NO_ROUTE, buffer, length)
            return null
        }
        observe { it.onFlowDecided(key, uid, lane.id, (decision as RouteDecision.ToEngine).byApp) }
        // The flow is remembered even if the engine has failed, so it keeps being refused
        // instead of being decided again.
        synchronized(tableLock) { table.put(key, lane.id, now) }
        return lane
    }

    private fun downlinkLoop(lane: Lane) {
        val buffer = ByteArray(bufferSize)
        try {
            while (!stopRequested.get() && !lane.failed.get()) {
                when (val n = lane.port.receive(buffer, pollMillis)) {
                    0 -> Unit
                    -1 -> { fail(lane, IOException("The engine closed")); return }
                    in 1..bufferSize -> if (!deliver(lane, buffer, n)) return
                    else -> lane.downlinkInvalid.incrementAndGet()
                }
            }
        } catch (e: RuntimeException) {
            fail(lane, e)
        }
    }

    /** False when the tunnel can no longer be written; the lane is then failed. */
    private fun deliver(lane: Lane, buffer: ByteArray, n: Int): Boolean {
        val info = (PacketParser.parse(buffer, n) as? ParseResult.Valid)?.info
        val key = info?.let { (FlowClassifier.classify(it, buffer, n) as? Classification.Flow)?.key }
        if (key == null) {
            lane.downlinkInvalid.incrementAndGet()
            return true
        }
        val owner = synchronized(tableLock) { table.lookup(key.reversed(), clock()) }
        if (owner != lane.id) {
            lane.downlinkUnmapped.incrementAndGet()
            return true
        }
        return when (val r = writer.write(buffer, n)) {
            WriteResult.Written -> {
                lane.downlinkPackets.incrementAndGet()
                observe(key.reversed(), false, PacketOutcome.FORWARDED, buffer, n)
                true
            }
            is WriteResult.Rejected -> { lane.downlinkInvalid.incrementAndGet(); true }
            is WriteResult.Failed -> { fail(lane, r.error); false }
        }
    }

    private fun fail(lane: Lane, error: Throwable) {
        if (!stopRequested.get() && lane.failed.compareAndSet(false, true)) onLaneFailure(lane.id, error)
    }

    companion object {
        private const val TCP = 6
        private const val UDP = 17
        const val DEFAULT_MAX_FLOWS = 4096
        const val DEFAULT_IDLE_MILLIS = 120_000L
        const val DEFAULT_BUFFER_SIZE = 32 * 1024
        const val POLL_MILLIS = 250L
        const val STOP_TIMEOUT_MILLIS = 2_000L
    }
}
