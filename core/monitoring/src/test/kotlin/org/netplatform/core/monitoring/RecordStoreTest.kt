package org.netplatform.core.monitoring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordStoreTest {
    private fun flow(end: Long, uid: Int? = 1, dst: String = "1.2.3.4", host: String? = null) =
        FlowRecord(6, dst, 443, uid, Attribution.CONFIRMED, host, end - 10, end, 1, 2, 1, 1, "e", RuleKind.APP, FlowResult.FORWARDED)

    @Test fun retentionRemovesOldAndExcessRecords() {
        val s = InMemoryRecordStore()
        val day = 24L * 3600 * 1000
        s.addFlow(flow(1 * day)); s.addFlow(flow(9 * day)); s.addFlow(flow(10 * day))
        s.addDns(DnsRecord(1 * day, 1, Attribution.CONFIRMED, "a.example", 1))
        s.applyRetention(10 * day, RetentionPolicy(maxAgeMillis = 7 * day))
        assertEquals(2, s.flowCount()); assertEquals(0, s.dnsCount())
        repeat(150) { s.addFlow(flow(10 * day)) }
        s.applyRetention(10 * day, RetentionPolicy(maxFlowRecords = 100))
        assertEquals(100, s.flowCount())
    }

    @Test fun newestComesFirstAndDeletionWorks() {
        val s = InMemoryRecordStore()
        s.addFlow(flow(100, uid = 1)); s.addFlow(flow(200, uid = 2))
        assertEquals(200L, s.flows(1).single().endMillis)
        s.deleteForUid(2); assertEquals(1, s.flowCount())
        s.deleteAll(); assertEquals(0, s.flowCount())
    }

    @Test fun retentionLimitsAreValidated() {
        for (bad in listOf({ RetentionPolicy(maxAgeMillis = 1) }, { RetentionPolicy(maxFlowRecords = 5) }, { RetentionPolicy(maxDnsRecords = 10_000_000) })) {
            assertTrue(runCatching { bad() }.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test fun csvNeutralisesFormulasAndQuotes() {
        val csv = RecordExporter.flowsCsv(listOf(flow(5, host = "=cmd,x")), Redaction.NONE)
        assertTrue(csv.contains("\"'=cmd,x\""))
        assertEquals(2, csv.trim().lines().size)
    }

    @Test fun reducedExportDropsNamesAndCoarsensAddresses() {
        val csv = RecordExporter.flowsCsv(listOf(flow(5, dst = "203.0.113.77", host = "example.org")), Redaction.REDUCED)
        assertTrue(csv.contains("203.0.113.0,"))
        assertTrue(!csv.contains("example.org") && !csv.contains("113.77"))
        assertEquals("2001:db8:1::", RecordExporter.reduce("2001:db8:1:2:3:4:5:6"))
        assertEquals("", RecordExporter.reduce("not-an-address"))
        assertTrue(!RecordExporter.dnsCsv(listOf(DnsRecord(1, 1, Attribution.CONFIRMED, "secret.example", 1)), Redaction.REDUCED).contains("secret"))
    }

    @Test fun labelsNeverOverclaim() {
        val l = AppLabeler { uid -> when (uid) { 1 -> listOf("a.app"); 2 -> listOf("b.app", "a.app"); else -> emptyList() } }
        assertEquals(AppLabel("a.app", Attribution.CONFIRMED), l.label(1, Attribution.CONFIRMED))
        assertEquals(Attribution.BEST_EFFORT, l.label(2, Attribution.CONFIRMED).confidence)
        assertTrue(l.label(2, Attribution.CONFIRMED).text.contains("shared uid"))
        assertEquals(Attribution.BEST_EFFORT, l.label(3, Attribution.CONFIRMED).confidence)
        assertEquals(AppLabel("Unknown app", Attribution.UNKNOWN), l.label(1, Attribution.UNKNOWN))
        assertEquals(AppLabel("Unknown app", Attribution.UNKNOWN), l.label(null, Attribution.CONFIRMED))
    }
}
