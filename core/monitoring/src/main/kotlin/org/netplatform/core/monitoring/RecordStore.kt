package org.netplatform.core.monitoring

/**
 * Where finished records go. Records stay on the device. The in-memory store below is used by
 * tests and as the default; a database-backed store implements the same interface.
 */
interface RecordStore {
    fun addFlow(record: FlowRecord)
    fun addDns(record: DnsRecord)

    /** Newest first. */
    fun flows(limit: Int): List<FlowRecord>
    fun dns(limit: Int): List<DnsRecord>
    fun flowCount(): Int
    fun dnsCount(): Int

    /** Removes records older than the policy allows and trims to its size limits. */
    fun applyRetention(nowMillis: Long, policy: RetentionPolicy)

    /** Deletes everything. */
    fun deleteAll()

    /** Deletes the flow and DNS records of one app. */
    fun deleteForUid(uid: Int)
}

class InMemoryRecordStore : RecordStore {
    private val lock = Any()
    private val flowList = ArrayDeque<FlowRecord>()
    private val dnsList = ArrayDeque<DnsRecord>()

    override fun addFlow(record: FlowRecord) = synchronized(lock) { flowList.addFirst(record) }
    override fun addDns(record: DnsRecord) = synchronized(lock) { dnsList.addFirst(record) }
    override fun flows(limit: Int): List<FlowRecord> = synchronized(lock) { flowList.take(limit.coerceAtLeast(0)) }
    override fun dns(limit: Int): List<DnsRecord> = synchronized(lock) { dnsList.take(limit.coerceAtLeast(0)) }
    override fun flowCount(): Int = synchronized(lock) { flowList.size }
    override fun dnsCount(): Int = synchronized(lock) { dnsList.size }

    override fun applyRetention(nowMillis: Long, policy: RetentionPolicy) = synchronized(lock) {
        val cutoff = nowMillis - policy.maxAgeMillis
        flowList.removeAll { it.endMillis < cutoff }
        dnsList.removeAll { it.timeMillis < cutoff }
        while (flowList.size > policy.maxFlowRecords) flowList.removeLast()
        while (dnsList.size > policy.maxDnsRecords) dnsList.removeLast()
    }

    override fun deleteAll() = synchronized(lock) { flowList.clear(); dnsList.clear() }

    override fun deleteForUid(uid: Int) = synchronized(lock) {
        flowList.removeAll { it.uid == uid }
        dnsList.removeAll { it.uid == uid }
        Unit
    }
}
