package org.netplatform.core.monitoring

/** One row of Android's usage statistics: bytes an app used on one kind of network in a time slice. */
data class UsageBucket(val uid: Int, val rxBytes: Long, val txBytes: Long, val wifi: Boolean)

/** Totals for one uid over the whole period. These are aggregated counters, not connections. */
data class UsageTotal(val uid: Int, val wifiRx: Long, val wifiTx: Long, val mobileRx: Long, val mobileTx: Long) {
    val total: Long get() = saturatedSum(wifiRx, wifiTx, mobileRx, mobileTx)
}

internal fun saturatedSum(vararg values: Long): Long {
    var sum = 0L
    for (v in values) sum = if (Long.MAX_VALUE - sum < v) Long.MAX_VALUE else sum + v
    return sum
}

object UsageAggregator {
    /** Sums buckets per uid and returns the [limit] biggest users first. Negative byte counts are ignored. */
    fun merge(buckets: Iterable<UsageBucket>, limit: Int = 100): List<UsageTotal> {
        val byUid = HashMap<Int, LongArray>() // wifiRx, wifiTx, mobileRx, mobileTx
        for (b in buckets) {
            val a = byUid.getOrPut(b.uid) { LongArray(4) }
            val base = if (b.wifi) 0 else 2
            a[base] = saturatedSum(a[base], b.rxBytes.coerceAtLeast(0))
            a[base + 1] = saturatedSum(a[base + 1], b.txBytes.coerceAtLeast(0))
        }
        return byUid.map { (uid, a) -> UsageTotal(uid, a[0], a[1], a[2], a[3]) }
            .filter { it.total > 0 }
            .sortedWith(compareByDescending<UsageTotal> { it.total }.thenBy { it.uid })
            .take(limit.coerceAtLeast(0))
    }
}
