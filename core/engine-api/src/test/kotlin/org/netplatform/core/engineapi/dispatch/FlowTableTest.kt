package org.netplatform.core.engineapi.dispatch

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FlowTableTest {
    private fun key(port: Int) = FlowKey(17, InetAddress.getByName("10.0.0.1"), port, InetAddress.getByName("10.0.0.2"), 53)

    @Test
    fun theTableNeverGrowsPastItsLimitAndDropsTheLeastRecentlyUsed() {
        val t = FlowTable(maxFlows = 3, idleMillis = 1_000)
        t.put(key(1), "a", 0); t.put(key(2), "a", 0); t.put(key(3), "b", 0)
        t.lookup(key(1), 1) // key 2 is now the least recently used
        t.put(key(4), "b", 2)
        assertEquals(3, t.size)
        assertEquals(1L, t.evictions)
        assertNull(t.lookup(key(2), 3))
        assertEquals("a", t.lookup(key(1), 3))
        repeat(1000) { t.put(key(10 + it), "a", 4) }
        assertEquals(3, t.size)
    }

    @Test
    fun idleFlowsAreForgottenAndUseKeepsThemAlive() {
        val t = FlowTable(maxFlows = 10, idleMillis = 100)
        t.put(key(1), "a", 0)
        assertEquals("a", t.lookup(key(1), 90))
        assertEquals("a", t.lookup(key(1), 180)) // refreshed at 90
        assertNull(t.lookup(key(1), 400))
        assertEquals(0, t.size)
    }
}
