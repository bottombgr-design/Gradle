package org.netplatform.core.engineapi.dispatch

/** What happened to one uplink packet. */
enum class PacketOutcome {
    FORWARDED,
    /** No rule routes the flow. The packet was dropped. */
    NO_ROUTE,
    /** The engine for the flow has failed. The packet was dropped, not sent elsewhere. */
    ENGINE_FAILED,
    /** The engine's queue was full or closed. */
    ENGINE_REFUSED,
    /** App rules exist and the app that owns the flow could not be found. */
    OWNER_UNKNOWN,
}

/**
 * Receives metadata about the traffic a [Dispatcher] handles. It is for monitoring only and has no
 * say in routing.
 *
 * Contract for implementers: return quickly and never block (calls come from the tunnel reader and
 * the engines' downlink threads), and do not keep [packet]. The buffer holds a full IP packet that
 * is reused after the call; an implementer may read only the headers and the plain DNS fields the
 * product documents, and must never store payload bytes. The dispatcher catches anything an
 * observer throws, so a faulty observer cannot stop forwarding.
 */
interface FlowObserver {
    /** A flow was routed (or found to have no route). [laneId] is null when nothing routes it. */
    fun onFlowDecided(key: FlowKey, uid: Int?, laneId: String?, byApp: Boolean)

    /**
     * One packet. [key] is the flow as the app sees it (source is the app's side), also for
     * downlink packets. [outcome] is always [PacketOutcome.FORWARDED] for downlink.
     */
    fun onPacket(key: FlowKey, uplink: Boolean, outcome: PacketOutcome, packet: ByteArray, length: Int)
}
