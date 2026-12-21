package org.netplatform.android.engine

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.netplatform.core.common.EngineTunResult
import org.netplatform.core.common.TunConfig
import org.netplatform.core.engineapi.DescriptorProtector
import org.netplatform.core.engineapi.EndpointResolver
import org.netplatform.core.engineapi.EngineResult
import org.netplatform.core.engineapi.ProtocolEngine
import org.netplatform.core.vpnservice.EngineStartResult
import org.netplatform.core.vpnservice.EngineTunnelPlan
import org.netplatform.core.vpnservice.TunnelServices
import org.netplatform.engines.wireguard.WireGuardNativeBackend
import org.netplatform.engines.wireguard.WireGuardProfile

/**
 * Connects the backend's "protect a socket" and "resolve a host" requests to the running VPN
 * service. With no service attached both fail, so an engine started without one cannot use
 * an unprotected socket or resolve through the tunnel.
 */
class LateBoundTunnelServices : DescriptorProtector, EndpointResolver {
    private val lock = Any()
    private var current: TunnelServices? = null
    private var users = 0

    private val services: TunnelServices? get() = synchronized(lock) { current }

    /** Plans that run at the same time share this object; the services go away with the last one. */
    fun acquire(services: TunnelServices) = synchronized(lock) {
        current = services
        users++
    }

    fun release() = synchronized(lock) {
        if (users > 0 && --users == 0) current = null
    }

    override fun protect(fd: Int): Boolean = services?.protect(fd) ?: false

    override suspend fun resolve(host: String): List<String>? = services?.resolve(host)
}

sealed interface WireGuardPlanResult {
    data class Ready(val plan: EngineTunnelPlan) : WireGuardPlanResult

    /** [reason] is safe to show to the user. */
    data class Rejected(val reason: String) : WireGuardPlanResult
}

/**
 * Runs one WireGuard profile through the engine lifecycle inside the service's tunnel.
 * A plan serves one session: [stop] makes it unusable, so a start that arrives after the stop
 * cannot bring an engine up that nobody will stop.
 */
class WireGuardTunnelPlan private constructor(
    override val tunConfig: TunConfig,
    private val profile: WireGuardProfile,
    private val backend: WireGuardNativeBackend,
    private val late: LateBoundTunnelServices,
    private val newEngine: () -> ProtocolEngine,
) : EngineTunnelPlan {
    private val mutex = Mutex()
    private var engine: ProtocolEngine? = null
    private var stopped = false
    private var acquired = false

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
        fun create(
            profile: WireGuardProfile,
            backend: WireGuardNativeBackend,
            late: LateBoundTunnelServices,
            newEngine: () -> ProtocolEngine,
        ): WireGuardPlanResult {
            val routes = profile.peers.flatMap { it.allowedIps }
            return when (val tun = TunConfig.forEngine(profile.iface.mtu ?: DEFAULT_MTU, profile.iface.addresses, routes)) {
                is EngineTunResult.Rejected -> WireGuardPlanResult.Rejected(tun.reason)
                is EngineTunResult.Ready ->
                    WireGuardPlanResult.Ready(WireGuardTunnelPlan(tun.config, profile, backend, late, newEngine))
            }
        }

        private const val DEFAULT_MTU = 1420
    }
}
