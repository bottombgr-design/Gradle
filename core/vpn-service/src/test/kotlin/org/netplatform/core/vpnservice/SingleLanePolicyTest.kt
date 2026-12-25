package org.netplatform.core.vpnservice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.netplatform.core.common.IpPrefix
import org.netplatform.core.engineapi.dispatch.RouteDecision

class SingleLanePolicyTest {
    @Test fun everyCapturedRouteGoesToTheOneEngine() {
        val routes = listOf(IpPrefix.parse("10.9.0.2/32")!!, IpPrefix.parse("192.0.2.0/24")!!, IpPrefix.parse("2001:db8::/48")!!)
        val policy = SingleLanePolicy.forRoutes(routes + routes[0])!! // a duplicate is tolerated
        assertEquals(RouteDecision.ToEngine(SingleLanePolicy.LANE_ID, false), policy.decide(null, java.net.InetAddress.getByName("192.0.2.77")))
        assertEquals(RouteDecision.NoRoute, policy.decide(null, java.net.InetAddress.getByName("8.8.8.8")))
    }

    @Test fun noRoutesMeansNoPolicy() {
        assertNull(SingleLanePolicy.forRoutes(emptyList()))
        assertNotNull(SingleLanePolicy.forRoutes(listOf(IpPrefix.parse("10.0.0.1/32")!!)))
    }
}
