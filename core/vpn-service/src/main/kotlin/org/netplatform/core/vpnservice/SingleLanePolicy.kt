package org.netplatform.core.vpnservice

import org.netplatform.core.common.IpPrefix
import org.netplatform.core.engineapi.dispatch.DestinationRule
import org.netplatform.core.engineapi.dispatch.RoutePolicy
import org.netplatform.core.engineapi.dispatch.RoutePolicyResult

/**
 * Lets a one-engine tunnel run through the dispatcher, so it can be monitored like a multi-engine
 * one. Every route the tunnel captures goes to the one engine, which is what the plain pump does.
 */
object SingleLanePolicy {
    const val LANE_ID = "engine"

    /** Returns null if the routes cannot be expressed as a policy; the caller then keeps the plain pump. */
    fun forRoutes(routes: List<IpPrefix>): RoutePolicy? {
        if (routes.isEmpty()) return null
        val rules = routes.distinct().map { DestinationRule(it, LANE_ID) }
        return (RoutePolicy.create(rules, emptyList(), setOf(LANE_ID)) as? RoutePolicyResult.Ready)?.policy
    }
}
