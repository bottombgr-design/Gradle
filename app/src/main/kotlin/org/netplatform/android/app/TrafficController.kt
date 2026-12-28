package org.netplatform.android.app

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Process
import android.provider.Settings
import android.text.format.Formatter
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.netplatform.android.R
import org.netplatform.core.common.VpnState
import org.netplatform.core.monitoring.AppLabeler
import org.netplatform.core.monitoring.Attribution
import org.netplatform.core.monitoring.FlowMonitor
import org.netplatform.core.monitoring.FlowRecord
import org.netplatform.core.monitoring.FlowResult
import org.netplatform.core.monitoring.PackageResolver
import org.netplatform.core.monitoring.RecordExporter
import org.netplatform.core.monitoring.Redaction
import org.netplatform.core.monitoring.RetentionPolicy
import org.netplatform.core.monitoring.UsageAggregator
import org.netplatform.core.monitoring.UsageBucket
import org.netplatform.core.vpnservice.MonitorRuntime
import org.netplatform.core.vpnservice.VpnRuntime
import org.netplatform.data.trafficstore.SqliteRecordStore
import org.netplatform.feature.traffic.TrafficPanel
import org.netplatform.feature.traffic.TrafficRow
import org.netplatform.feature.traffic.TrafficSnapshot
import org.netplatform.feature.traffic.UsageResult

/**
 * Connects the monitor, the record store and the settings to the traffic screen. Monitoring is off
 * until the person turns it on, and the choice is remembered.
 */
class TrafficController(
    context: Context,
    private val monitor: FlowMonitor,
    private val store: SqliteRecordStore,
    private val settings: DataStore<Preferences>,
    private val scope: CoroutineScope,
) : TrafficPanel {
    private val context = context.applicationContext
    private val _enabled = MutableStateFlow(false)
    private val _retention = MutableStateFlow(DEFAULT_DAYS)
    override val enabled: StateFlow<Boolean> = _enabled
    override val retentionDays: StateFlow<Int> = _retention

    private val labeler = AppLabeler(PackageResolver { uid -> this.context.packageManager.getPackagesForUid(uid)?.toList().orEmpty() })

    init {
        MonitorRuntime.monitor = monitor
        scope.launch {
            settings.data.collect { prefs ->
                val on = prefs[ENABLED] ?: false
                val days = (prefs[DAYS] ?: DEFAULT_DAYS).takeIf { it in TrafficPanel.RETENTION_CHOICES } ?: DEFAULT_DAYS
                _enabled.value = on
                _retention.value = days
                monitor.setEnabled(on)
                store.retention = RetentionPolicy(maxAgeMillis = days * DAY_MILLIS)
            }
        }
        scope.launch(Dispatchers.IO) { runCatching { store.applyRetention(System.currentTimeMillis(), store.retention) } }
    }

    override fun setEnabled(on: Boolean) {
        _enabled.value = on
        monitor.setEnabled(on)
        scope.launch { settings.edit { it[ENABLED] = on } }
    }

    override fun setRetentionDays(days: Int) {
        if (days !in TrafficPanel.RETENTION_CHOICES) return
        _retention.value = days
        val policy = RetentionPolicy(maxAgeMillis = days * DAY_MILLIS)
        store.retention = policy
        scope.launch {
            settings.edit { it[DAYS] = days }
            withContext(Dispatchers.IO) { runCatching { store.applyRetention(System.currentTimeMillis(), policy) } }
        }
    }

    override fun deleteAll() {
        monitor.flush() // open flows are queued first, then everything is removed
        scope.launch(Dispatchers.IO) { runCatching { store.awaitIdle(); store.deleteAll() } }
    }

    private fun hasUsageAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    }

    override fun openUsageAccessSettings() {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { context.startActivity(intent) } catch (_: RuntimeException) {
            context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Aggregated per-app totals for the last day from Android's usage statistics. Independent of the monitor and of any tunnel. */
    override suspend fun usage(): UsageResult = withContext(Dispatchers.IO) {
        if (!hasUsageAccess()) return@withContext UsageResult.NeedsPermission
        val manager = context.getSystemService(NetworkStatsManager::class.java) ?: return@withContext UsageResult.Unavailable
        val end = System.currentTimeMillis()
        val start = end - USAGE_HOURS * 3_600_000L
        val buckets = mutableListOf<UsageBucket>()
        var answered = false
        for ((type, wifi) in listOf(ConnectivityManager.TYPE_WIFI to true, ConnectivityManager.TYPE_MOBILE to false)) {
            try {
                @Suppress("DEPRECATION")
                manager.querySummary(type, null, start, end).use { stats ->
                    val b = NetworkStats.Bucket()
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(b)
                        buckets += UsageBucket(b.uid, b.rxBytes, b.txBytes, wifi)
                    }
                }
                answered = true
            } catch (_: RuntimeException) {
                // A network type the device cannot report on (no SIM, for example): the other one may still work.
            } catch (_: android.os.RemoteException) { }
        }
        if (!answered) return@withContext UsageResult.Unavailable
        val rows = UsageAggregator.merge(buckets).map { t ->
            val app = when {
                t.uid == NetworkStats.Bucket.UID_REMOVED -> org.netplatform.core.monitoring.AppLabel(context.getString(R.string.tc_usage_removed), Attribution.CONFIRMED)
                t.uid == NetworkStats.Bucket.UID_TETHERING -> org.netplatform.core.monitoring.AppLabel(context.getString(R.string.tc_usage_tethering), Attribution.CONFIRMED)
                t.uid < 0 -> org.netplatform.core.monitoring.AppLabel(context.getString(R.string.tc_usage_other), Attribution.UNKNOWN)
                else -> labeler.label(t.uid, Attribution.CONFIRMED)
            }
            TrafficRow(
                app.text,
                context.getString(R.string.tc_usage_detail, bytes(t.wifiRx), bytes(t.wifiTx), bytes(t.mobileRx), bytes(t.mobileTx)),
                app.confidence,
            )
        }
        UsageResult.Ready(rows, USAGE_HOURS)
    }

    override suspend fun exportCsv(reduced: Boolean): String = withContext(Dispatchers.IO) {
        monitor.sweep()
        store.awaitIdle()
        val redaction = if (reduced) Redaction.REDUCED else Redaction.NONE
        RecordExporter.flowsCsv(store.flows(EXPORT_LIMIT), redaction) + "\n" + RecordExporter.dnsCsv(store.dns(EXPORT_LIMIT), redaction)
    }

    override suspend fun snapshot(): TrafficSnapshot = withContext(Dispatchers.IO) {
        if (!_enabled.value) return@withContext TrafficSnapshot.EMPTY
        val history = runCatching { store.flows(HISTORY_READ) }.getOrDefault(emptyList())
        val dns = runCatching { store.dns(DNS_READ) }.getOrDefault(emptyList())
        val live = monitor.liveFlows(LIVE_READ)
        val stats = monitor.stats()
        TrafficSnapshot(
            live = live.map { f ->
                val app = labeler.label(f.uid, f.attribution)
                TrafficRow(
                    context.getString(R.string.tc_flow_title, app.text, f.hostname ?: f.destination, f.destinationPort),
                    detail(f.protocol, f.engineId, f.bytesUp, f.bytesDown, null),
                    app.confidence,
                )
            },
            history = history.map { r ->
                val app = labeler.label(r.uid, r.attribution)
                TrafficRow(
                    context.getString(R.string.tc_flow_title, app.text, r.hostname ?: r.destination, r.destinationPort),
                    detail(r.protocol, r.engineId, r.bytesUp, r.bytesDown, r),
                    app.confidence,
                )
            },
            destinations = history.groupBy { it.hostname ?: it.destination }.map { (name, list) ->
                TrafficRow(name, context.getString(R.string.tc_group_detail, list.size, bytes(list.sumOf { it.bytesUp + it.bytesDown })), null)
            }.sortedByDescending { it.detail.length }.take(GROUP_ROWS),
            applications = history.groupBy { it.uid to it.attribution }.map { (key, list) ->
                val app = labeler.label(key.first, key.second)
                TrafficRow(app.text, context.getString(R.string.tc_group_detail, list.size, bytes(list.sumOf { it.bytesUp + it.bytesDown })), app.confidence)
            }.take(GROUP_ROWS),
            dns = dns.map { d ->
                val app = labeler.label(d.uid, d.attribution)
                TrafficRow(d.name, context.getString(R.string.tc_dns_detail, app.text, dnsType(d.queryType)), app.confidence)
            },
            receiving = VpnRuntime.status.value.state == VpnState.RUNNING && stats.activeFlows > 0,
        )
    }

    private fun detail(protocol: Int, engine: String?, up: Long, down: Long, record: FlowRecord?): String {
        val base = context.getString(
            R.string.tc_flow_detail, protocolName(protocol), engine ?: context.getString(R.string.tc_no_engine), bytes(up), bytes(down),
        )
        return if (record == null) base else base + " · " + resultText(record.result)
    }

    private fun resultText(r: FlowResult) = context.getString(
        when (r) {
            FlowResult.FORWARDED -> R.string.tc_result_forwarded
            FlowResult.PARTIAL -> R.string.tc_result_partial
            FlowResult.REFUSED_NO_ROUTE -> R.string.tc_result_no_route
            FlowResult.REFUSED_ENGINE_FAILED -> R.string.tc_result_engine_failed
            FlowResult.REFUSED_OWNER_UNKNOWN -> R.string.tc_result_owner_unknown
        },
    )

    private fun bytes(n: Long) = Formatter.formatShortFileSize(context, n)

    private fun protocolName(p: Int) = when (p) { 6 -> "TCP"; 17 -> "UDP"; 1 -> "ICMP"; 58 -> "ICMPv6"; else -> "IP $p" }

    private fun dnsType(t: Int) = when (t) { 1 -> "A"; 28 -> "AAAA"; 5 -> "CNAME"; 15 -> "MX"; 16 -> "TXT"; 65 -> "HTTPS"; else -> "type $t" }

    companion object {
        private val ENABLED = booleanPreferencesKey("traffic_monitor_enabled")
        private val DAYS = intPreferencesKey("traffic_retention_days")
        private const val DEFAULT_DAYS = 7
        private const val DAY_MILLIS = 24L * 60 * 60 * 1000
        private const val HISTORY_READ = 500
        private const val DNS_READ = 300
        private const val LIVE_READ = 100
        private const val GROUP_ROWS = 100
        private const val EXPORT_LIMIT = 2000
        private const val USAGE_HOURS = 24
    }
}
