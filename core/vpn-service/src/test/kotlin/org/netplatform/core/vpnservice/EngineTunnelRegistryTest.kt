package org.netplatform.core.vpnservice

import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.netplatform.core.common.IpPrefix
import org.netplatform.core.common.TunConfig

class EngineTunnelRegistryTest {
    private fun plan() = object : EngineTunnelPlan {
        override val tunConfig = TunConfig(1420, listOf(IpPrefix("10.9.0.1", 32)), listOf(IpPrefix("10.9.0.2", 32)))
        override suspend fun start(services: TunnelServices): EngineStartResult = EngineStartResult.Failed("unused")
        override suspend fun stop() = Unit
    }

    @Test
    fun aPlanIsHandedOutOnce() {
        val p = plan()
        EngineTunnelRegistry.submit(p, nowMillis = 1_000)
        assertSame(p, EngineTunnelRegistry.take(nowMillis = 1_001))
        assertNull(EngineTunnelRegistry.take(nowMillis = 1_002))
    }

    @Test
    fun aStalePlanIsDiscardedAndNotKept() {
        EngineTunnelRegistry.submit(plan(), nowMillis = 1_000)
        assertNull(EngineTunnelRegistry.take(nowMillis = 1_000 + EngineTunnelRegistry.MAX_AGE_MILLIS + 1))
        assertNull(EngineTunnelRegistry.take(nowMillis = 1_001))
    }

    @Test
    fun aNewerSubmissionReplacesAnOlderOne() {
        val a = plan()
        val b = plan()
        EngineTunnelRegistry.submit(a, nowMillis = 1_000)
        EngineTunnelRegistry.submit(b, nowMillis = 1_001)
        assertSame(b, EngineTunnelRegistry.take(nowMillis = 1_002))
        assertNull(EngineTunnelRegistry.take(nowMillis = 1_003))
    }

    @Test
    fun nothingSubmittedMeansNoPlan() {
        EngineTunnelRegistry.take()
        assertNull(EngineTunnelRegistry.take())
    }
}
