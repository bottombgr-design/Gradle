package org.netplatform.core.monitoring

import org.junit.Assert.assertEquals
import org.junit.Test

class UsageAggregatorTest {
    @Test fun sumsPerUidAndSplitsWifiFromMobile() {
        val r = UsageAggregator.merge(
            listOf(
                UsageBucket(10001, 100, 10, true), UsageBucket(10001, 50, 5, true), UsageBucket(10001, 7, 3, false),
                UsageBucket(10002, 1000, 1, false),
            ),
        )
        assertEquals(listOf(10002, 10001), r.map { it.uid })
        assertEquals(UsageTotal(10001, 150, 15, 7, 3), r[1])
        assertEquals(175L, r[1].total)
    }

    @Test fun ignoresNegativeAndEmptyAndLimitsTheList() {
        val buckets = (1..10).map { UsageBucket(it, it.toLong(), 0, true) } + UsageBucket(99, -5, -5, true) + UsageBucket(98, 0, 0, false)
        val r = UsageAggregator.merge(buckets, limit = 3)
        assertEquals(listOf(10, 9, 8), r.map { it.uid })
    }

    @Test fun neverOverflows() {
        val r = UsageAggregator.merge(listOf(UsageBucket(1, Long.MAX_VALUE, Long.MAX_VALUE, true), UsageBucket(1, Long.MAX_VALUE, 5, true)))
        assertEquals(Long.MAX_VALUE, r.single().total)
    }
}
