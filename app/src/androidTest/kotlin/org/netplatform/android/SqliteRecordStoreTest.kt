package org.netplatform.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.netplatform.core.monitoring.Attribution
import org.netplatform.core.monitoring.DnsRecord
import org.netplatform.core.monitoring.FlowRecord
import org.netplatform.core.monitoring.FlowResult
import org.netplatform.core.monitoring.RetentionPolicy
import org.netplatform.core.monitoring.RuleKind
import org.netplatform.data.trafficstore.SqliteRecordStore

@RunWith(AndroidJUnit4::class)
class SqliteRecordStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "traffic-test.db"
    private lateinit var store: SqliteRecordStore

    @Before fun open() {
        context.deleteDatabase(name)
        store = SqliteRecordStore(context, name)
    }

    @After fun close() { context.deleteDatabase(name) }

    // Records are relative to the real clock: the store's own retention (7 days) removes older ones.
    private val now = System.currentTimeMillis()

    private fun flow(end: Long, uid: Int? = 10001, host: String? = null) =
        FlowRecord(17, "10.9.0.2", 9, uid, if (uid == null) Attribution.UNKNOWN else Attribution.CONFIRMED, host, end - 5, end, 100, 200, 2, 3, "wireguard", RuleKind.DESTINATION, FlowResult.FORWARDED)

    @Test fun storesAndReadsBackRecordsNewestFirst() {
        store.addFlow(flow(now - 2_000, host = "example.org")); store.addFlow(flow(now - 1_000, uid = null))
        store.addDns(DnsRecord(now - 1_500, 10001, Attribution.CONFIRMED, "example.org", 1))
        assertTrue(store.awaitIdle())
        val flows = store.flows(10)
        assertEquals(listOf(now - 1_000, now - 2_000), flows.map { it.endMillis })
        assertEquals(null, flows[0].uid); assertEquals(Attribution.UNKNOWN, flows[0].attribution)
        assertEquals("example.org", flows[1].hostname); assertEquals(RuleKind.DESTINATION, flows[1].rule)
        assertEquals(200L, flows[1].bytesDown)
        assertEquals("example.org", store.dns(5).single().name)
        assertEquals(2, store.flowCount()); assertEquals(1, store.dnsCount())
    }

    @Test fun retentionAndDeletionWork() {
        val day = 24L * 3600 * 1000
        store.addFlow(flow(now - 8 * day)); store.addFlow(flow(now - day)); store.addFlow(flow(now, uid = 10002))
        store.addDns(DnsRecord(now - 8 * day, 10001, Attribution.CONFIRMED, "old.example", 1))
        assertTrue(store.awaitIdle())
        store.applyRetention(now, RetentionPolicy(maxAgeMillis = 7 * day))
        assertEquals(2, store.flowCount()); assertEquals(0, store.dnsCount())
        store.deleteForUid(10002); assertEquals(1, store.flowCount())
        repeat(150) { store.addFlow(flow(now - it)) }
        assertTrue(store.awaitIdle())
        store.applyRetention(now, RetentionPolicy(maxFlowRecords = 100))
        assertEquals(100, store.flowCount())
        store.deleteAll()
        assertEquals(0, store.flowCount()); assertEquals(0, store.dnsCount())
    }
}
