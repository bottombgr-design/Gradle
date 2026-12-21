package org.netplatform.core.vpnservice

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.netplatform.core.common.EngineTunResult
import org.netplatform.core.common.IpPrefix
import org.netplatform.core.common.TunConfig
import org.netplatform.core.engineapi.IpPacketPort
import org.netplatform.core.engineapi.dispatch.AppRule
import org.netplatform.core.engineapi.dispatch.DestinationRule
import org.netplatform.core.engineapi.dispatch.FlowOwnerResolver
import org.netplatform.core.engineapi.dispatch.RoutePolicy
import org.netplatform.core.engineapi.dispatch.RoutePolicyResult

/** One engine of a multi-engine tunnel. [id] is our own constant (such as "wireguard"), never imported text. */
class LanePlan(val id: String, val plan: EngineTunnelPlan)

sealed interface DispatchingPlanResult {
    data class Ready(val plan: EngineTunnelPlan, val warnings: List<String>) : DispatchingPlanResult

    /** [reason] is safe to show to the user. */
    data class Rejected(val reason: String) : DispatchingPlanResult
}

/**
 * Runs several engine plans inside one tunnel. Each engine's own routes become destination rules
 * for that engine; [appRules] pick an engine for an app's traffic that arrives in the tunnel.
 * (They do not pull an app's other traffic into the tunnel: only the routes do that.)
 *
 * The tunnel has one MTU (the smallest among the engines) and one address list. An engine that
 * checks the source address ([EngineTunnelPlan.sourceAddressMatters]) needs its own address to be
 * the one the system uses, and there is no address translation, so two such engines can run
 * together only if they use the same addresses.
 *
 * If any engine fails to start, those already started are stopped and the whole start fails.
 */
class DispatchingTunnelPlan private constructor(
    override val tunConfig: TunConfig,
    private val lanes: List<LanePlan>,
    private val policy: RoutePolicy,
    private val owners: FlowOwnerResolver,
) : EngineTunnelPlan {
    private val mutex = Mutex()
    private var stopped = false

    override suspend fun start(services: TunnelServices): EngineStartResult = mutex.withLock {
        if (stopped) return EngineStartResult.Failed("The tunnel was stopped before the engines started")
        val ports = linkedMapOf<String, IpPacketPort>()
        for (lane in lanes) {
            when (val result = lane.plan.start(services)) {
                is EngineStartResult.Started -> ports[lane.id] = result.port
                is EngineStartResult.StartedLanes -> {
                    stopAll()
                    return EngineStartResult.Failed("An engine plan cannot contain other engines")
                }
                is EngineStartResult.Failed -> {
                    stopAll()
                    return EngineStartResult.Failed("The ${lane.id} engine did not start: ${result.message}")
                }
            }
        }
        EngineStartResult.StartedLanes(ports, policy, owners)
    }

    override suspend fun stop() = mutex.withLock {
        stopped = true
        stopAll()
    }

    /** Stops every lane, even if one of them throws. Caller holds the mutex. */
    private suspend fun stopAll() {
        var cancelled: CancellationException? = null
        for (lane in lanes) {
            try {
                lane.plan.stop()
            } catch (e: CancellationException) {
                cancelled = e
            } catch (_: Exception) {
                // The other engines must still be stopped.
            }
        }
        cancelled?.let { throw it }
    }

    companion object {
        fun create(
            lanes: List<LanePlan>,
            appRules: List<AppRule> = emptyList(),
            owners: FlowOwnerResolver = FlowOwnerResolver { null },
        ): DispatchingPlanResult {
            if (lanes.isEmpty()) return DispatchingPlanResult.Rejected("No engine was given")
            if (lanes.map { it.id }.toSet().size != lanes.size || lanes.any { it.id.isBlank() }) {
                return DispatchingPlanResult.Rejected("Each engine needs its own name")
            }
            val strict = lanes.filter { it.plan.sourceAddressMatters }
            val strictAddresses = strict.map { it.plan.tunConfig.addresses.toSet() }.distinct()
            if (strictAddresses.size > 1) {
                return DispatchingPlanResult.Rejected(
                    "These engines need different tunnel addresses, and address translation is not available, so they cannot run together",
                )
            }
            val addresses: List<IpPrefix> = (strict + lanes.filterNot { it.plan.sourceAddressMatters })
                .flatMap { it.plan.tunConfig.addresses }
            val routes = lanes.flatMap { it.plan.tunConfig.routes }
            val rules = lanes.flatMap { lane -> lane.plan.tunConfig.routes.map { DestinationRule(it, lane.id) } }
            val policy = when (val r = RoutePolicy.create(rules, appRules, lanes.map { it.id }.toSet())) {
                is RoutePolicyResult.Invalid -> return DispatchingPlanResult.Rejected(r.problems.joinToString(". "))
                is RoutePolicyResult.Ready -> r
            }
            val mtu = lanes.minOf { it.plan.tunConfig.mtu }
            return when (val tun = TunConfig.forEngine(mtu, addresses, routes)) {
                is EngineTunResult.Rejected -> DispatchingPlanResult.Rejected(tun.reason)
                is EngineTunResult.Ready ->
                    DispatchingPlanResult.Ready(DispatchingTunnelPlan(tun.config, lanes, policy.policy, owners), policy.warnings)
            }
        }
    }
}
