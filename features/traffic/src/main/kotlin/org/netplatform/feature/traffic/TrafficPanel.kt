package org.netplatform.feature.traffic

import kotlinx.coroutines.flow.StateFlow
import org.netplatform.core.monitoring.Attribution

/** One line of a list. [confidence] is null for rows that are not about an app. */
data class TrafficRow(val title: String, val detail: String, val confidence: Attribution?)

data class TrafficSnapshot(
    val live: List<TrafficRow>,
    val history: List<TrafficRow>,
    val destinations: List<TrafficRow>,
    val applications: List<TrafficRow>,
    val dns: List<TrafficRow>,
    /** True while the monitor is receiving metadata from a running tunnel. */
    val receiving: Boolean,
) {
    companion object { val EMPTY = TrafficSnapshot(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), false) }
}

/** What the traffic screen needs from the app. Implemented in the app module. */
interface TrafficPanel {
    val enabled: StateFlow<Boolean>
    val retentionDays: StateFlow<Int>
    suspend fun snapshot(): TrafficSnapshot
    fun setEnabled(on: Boolean)
    fun setRetentionDays(days: Int)
    fun deleteAll()

    /** Builds the text of an export. Nothing is written or sent until the person picks a target. */
    suspend fun exportCsv(reduced: Boolean): String

    companion object {
        val RETENTION_CHOICES = listOf(1, 7, 30)
    }
}
