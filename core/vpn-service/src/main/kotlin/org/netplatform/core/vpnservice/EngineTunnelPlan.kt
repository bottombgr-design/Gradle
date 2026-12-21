package org.netplatform.core.vpnservice

import java.util.concurrent.atomic.AtomicReference
import org.netplatform.core.common.TunConfig
import org.netplatform.core.engineapi.IpPacketPort
import org.netplatform.core.engineapi.dispatch.FlowOwnerResolver
import org.netplatform.core.engineapi.dispatch.RoutePolicy

/** What the service offers an engine while it starts. Valid until the engine is stopped. */
interface TunnelServices {
    /** Excludes the socket from the VPN. False means the socket must not be used. */
    fun protect(fd: Int): Boolean

    /** Resolves a host name on the underlying network, outside the tunnel. Null if it fails. */
    suspend fun resolve(host: String): List<String>?
}

sealed interface EngineStartResult {
    data class Started(val port: IpPacketPort) : EngineStartResult

    /** Several engines at once. The service runs a dispatcher over [lanes] (engine id to port). */
    data class StartedLanes(
        val lanes: Map<String, IpPacketPort>,
        val policy: RoutePolicy,
        val owners: FlowOwnerResolver,
    ) : EngineStartResult

    /** [message] has already been cleaned of secrets. */
    data class Failed(val message: String) : EngineStartResult
}

/**
 * One engine session for the single VpnService to run: which tunnel to create, how to start the
 * engine inside it and how to stop it. [start] and [stop] must be safe to call in either order
 * and from different threads (a stop can arrive while a start is still running), and [stop] must
 * be idempotent. The service calls [stop] for every plan it started, however the tunnel ends.
 */
interface EngineTunnelPlan {
    val tunConfig: TunConfig

    /**
     * True if the engine only accepts packets whose source is one of this plan's tunnel addresses
     * (WireGuard: the server checks it). False if it does not look at the source address (Xray).
     * The conservative default is true.
     */
    val sourceAddressMatters: Boolean get() = true

    suspend fun start(services: TunnelServices): EngineStartResult
    suspend fun stop()
}

/**
 * Hands the next plan to the service. A plan is used once and only if it is claimed soon after
 * it was submitted, so a plan left over from an abandoned start cannot be used by a later one.
 */
object EngineTunnelRegistry {
    private class Entry(val plan: EngineTunnelPlan, val submittedAtMillis: Long)

    private val pending = AtomicReference<Entry?>(null)

    fun submit(plan: EngineTunnelPlan, nowMillis: Long = System.currentTimeMillis()) {
        pending.set(Entry(plan, nowMillis))
    }

    /** Returns the submitted plan once, or null if there is none or it is stale. */
    fun take(nowMillis: Long = System.currentTimeMillis()): EngineTunnelPlan? {
        val entry = pending.getAndSet(null) ?: return null
        return entry.plan.takeIf { nowMillis - entry.submittedAtMillis <= MAX_AGE_MILLIS }
    }

    const val MAX_AGE_MILLIS = 30_000L
}
