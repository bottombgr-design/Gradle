package org.netplatform.core.tun


import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedPacketQueueTest {
    @Test
    fun neverGrowsPastCapacityAndCountsDrops() {
        val q = BoundedPacketQueue<Int>(2)
        assertTrue(q.offer(1))
        assertTrue(q.offer(2))
        assertFalse(q.offer(3))
        assertFalse(q.offer(4))
        assertEquals(2, q.size)
        assertEquals(2L, q.droppedCount)
    }

    @Test
    fun keepsOldestItemsInOrder() {
        val q = BoundedPacketQueue<Int>(2)
        q.offer(1); q.offer(2); q.offer(3)
        assertEquals(1, q.poll(10))
        assertEquals(2, q.poll(10))
        assertNull(q.poll(10))
    }

    @Test
    fun spaceIsReusableAfterPolling() {
        val q = BoundedPacketQueue<Int>(1)
        q.offer(1)
        q.poll(10)
        assertTrue(q.offer(2))
        assertEquals(0L, q.droppedCount)
    }

    @Test
    fun capacityMustBePositive() {
        assertThrows(IllegalArgumentException::class.java) { BoundedPacketQueue<Int>(0) }
    }
}
