package org.netplatform.android.engine

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.netplatform.core.common.EngineTunResult
import org.netplatform.core.common.IpPrefix
import org.netplatform.core.common.TunConfig
import org.netplatform.core.engineapi.EngineResult
import org.netplatform.core.engineapi.ProtocolEngine
import org.netplatform.core.vpnservice.EngineStartResult
import org.netplatform.core.vpnservice.EngineTunnelPlan
import org.netplatform.core.vpnservice.TunnelServices
import org.netplatform.engines.xray.XrayNativeBackend
import org.netplatform.engines.xray.XrayProfile

sealed interface XrayPlanResult {
    data class Ready(val plan: EngineTunnelPlan) : XrayPlanResult

    /** [reason] is safe to show to the user. */
    data class Rejected(val reason: String) : XrayPlanResult
}

/**
 * Runs one Xray profile through the engine lifecycle inside the service's tunnel.
 *
 * Xray's TUN inbound has no addresses or routes of its own, so the caller says which
 * destinations go through the tunnel. [TunConfig.forEngine] refuses routes that would take
 * most traffic until the kill switch exists. Like the WireGuard plan, it serves one session.
 */
class XrayTunnelPlan private constructor(
    override val tunConfig: TunConfig,
    private val profile: XrayProfile,
    private val backend: XrayNativeBackend,
    private val late: LateBoundTunnelServices,
    private val newEngine: () -> ProtocolEngine,
) : EngineTunnelPlan {
    private val mutex = Mutex()
    private var engine: ProtocolEngine? = null
    private var stopped = false
    private var acquired = false

    /** Xray terminates the connections itself and does not look at the source address. */
    override val sourceAddressMatters: Boolean = false

    override suspend fun start(services: TunnelServices): EngineStartResult = mutex.withLock {
        if (stopped) return EngineStartResult.Failed("The tunnel was stopped before the engine started")
        late.acquire(services)
        acquired = true
        val e = newEngine().also { engine = it }
        val steps = listOf<suspend () -> EngineResult<*>>(
            { e.initialize() },
            { e.prepare(profile) },
            { e.connect() },
        )
        for (step in steps) {
            val result = step()
            if (result is EngineResult.Failure) {
                teardown()
                return EngineStartResult.Failed(result.error.message)
            }
        }
        val port = backend.packetPort
        if (port == null) {
            teardown()
            return EngineStartResult.Failed("The engine started without a packet port")
        }
        EngineStartResult.Started(port)
    }

    override suspend fun stop() = mutex.withLock {
        stopped = true
        teardown()
    }

    /** Caller holds the mutex. */
    private suspend fun teardown() {
        engine?.let {
            it.disconnect()
            it.release()
        }
        engine = null
        if (acquired) {
            late.release()
            acquired = false
        }
    }

    companion object {
        /** A private benchmarking address (RFC 2544). Nothing on the internet uses it. */
        val DEFAULT_ADDRESSES = listOf(IpPrefix("198.18.0.1", 32))
        const val DEFAULT_MTU = 1400

        fun create(
            profile: XrayProfile,
            routes: List<IpPrefix>,
            backend: XrayNativeBackend,
            late: LateBoundTunnelServices,
            mtu: Int = DEFAULT_MTU,
            newEngine: () -> ProtocolEngine,
        ): XrayPlanResult =
            when (val tun = TunConfig.forEngine(mtu, DEFAULT_ADDRESSES, routes)) {
                is EngineTunResult.Rejected -> XrayPlanResult.Rejected(tun.reason)
                is EngineTunResult.Ready ->
                    XrayPlanResult.Ready(XrayTunnelPlan(tun.config, profile, backend, late, newEngine))
            }
    }
}
