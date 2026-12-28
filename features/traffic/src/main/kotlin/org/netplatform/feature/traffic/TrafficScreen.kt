package org.netplatform.feature.traffic

import android.content.Intent
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.netplatform.core.monitoring.Attribution
import org.netplatform.designsystem.components.EmptyState
import org.netplatform.designsystem.components.ScreenColumn
import org.netplatform.designsystem.components.SectionTitle
import org.netplatform.designsystem.components.StatusLabel
import org.netplatform.designsystem.components.StatusTone
import org.netplatform.designsystem.theme.MinTouchTarget
import org.netplatform.designsystem.theme.Spacing

private val tabs = listOf(
    R.string.traffic_live,
    R.string.traffic_history,
    R.string.traffic_destinations,
    R.string.traffic_applications,
    R.string.traffic_dns,
    R.string.traffic_usage,
)

private const val MAX_ROWS = 100
private const val USAGE_TAB = 5

@Composable
private fun UsagePane(usage: UsageResult?, onOpenSettings: () -> Unit, onRefresh: () -> Unit) {
    Column(Modifier.testTag(TrafficTags.USAGE_PANE), verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
        StatusLabel(stringResource(R.string.traffic_usage_label), StatusTone.WARNING)
        Text(stringResource(R.string.traffic_usage_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when (usage) {
            UsageResult.NeedsPermission -> {
                Text(stringResource(R.string.traffic_usage_permission))
                OutlinedButton(onClick = onOpenSettings, Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).testTag(TrafficTags.USAGE_SETTINGS)) {
                    Text(stringResource(R.string.traffic_usage_open_settings))
                }
            }
            UsageResult.Unavailable -> Text(stringResource(R.string.traffic_usage_unavailable))
            is UsageResult.Ready -> Text(stringResource(R.string.traffic_usage_period, usage.periodHours))
            null -> Unit
        }
        OutlinedButton(onClick = onRefresh, Modifier.heightIn(min = MinTouchTarget)) { Text(stringResource(R.string.traffic_usage_refresh)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrafficScreen(panel: TrafficPanel) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val enabled by panel.enabled.collectAsState()
    val retention by panel.retentionDays.collectAsState()
    var snapshot by remember { mutableStateOf(TrafficSnapshot.EMPTY) }
    var confirmDelete by remember { mutableStateOf(false) }
    var usage by remember { mutableStateOf<UsageResult?>(null) }
    var usageReload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val exportSubject = stringResource(R.string.traffic_export_subject)
    val exportChooser = stringResource(R.string.traffic_export_chooser)

    LaunchedEffect(enabled) {
        while (true) {
            snapshot = panel.snapshot()
            delay(2_000)
        }
    }

    LaunchedEffect(selected, usageReload) {
        if (selected == USAGE_TAB) usage = panel.usage()
    }

    fun share(reduced: Boolean) = scope.launch {
        val text = panel.exportCsv(reduced)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, exportSubject)
        }
        context.startActivity(Intent.createChooser(send, exportChooser))
    }

    ScreenColumn(stringResource(R.string.traffic_title)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)
                .toggleable(value = enabled, role = Role.Switch, onValueChange = panel::setEnabled)
                .testTag(TrafficTags.SWITCH),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
        ) {
            Text(stringResource(R.string.traffic_switch), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(checked = enabled, onCheckedChange = null)
        }
        Text(stringResource(R.string.traffic_scope_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when {
            !enabled -> StatusLabel(stringResource(R.string.traffic_state_off), StatusTone.INACTIVE)
            snapshot.receiving -> StatusLabel(stringResource(R.string.traffic_state_receiving), StatusTone.HEALTHY)
            else -> StatusLabel(stringResource(R.string.traffic_state_waiting), StatusTone.WARNING)
        }

        PrimaryScrollableTabRow(selectedTabIndex = selected) {
            tabs.forEachIndexed { index, label ->
                Tab(selected = index == selected, onClick = { selected = index }, modifier = Modifier.testTag(TrafficTags.TAB_PREFIX + index), text = { Text(stringResource(label)) })
            }
        }
        if (selected == USAGE_TAB) {
            UsagePane(usage, onOpenSettings = panel::openUsageAccessSettings, onRefresh = { usageReload++ })
        }
        val rows = when (selected) {
            0 -> snapshot.live
            1 -> snapshot.history
            2 -> snapshot.destinations
            3 -> snapshot.applications
            4 -> snapshot.dns
            else -> (usage as? UsageResult.Ready)?.rows.orEmpty()
        }
        val usageNotReady = selected == USAGE_TAB && usage !is UsageResult.Ready
        if (usageNotReady) {
            // The pane above says why there is nothing to list.
        } else if (rows.isEmpty()) {
            if (selected == USAGE_TAB) {
                EmptyState(stringResource(R.string.traffic_usage_empty), stringResource(R.string.traffic_usage_empty_detail))
            } else {
                EmptyState(stringResource(R.string.traffic_empty), stringResource(if (enabled) R.string.traffic_empty_on else R.string.traffic_empty_off))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
                rows.take(MAX_ROWS).forEach { RowItem(it) }
                if (rows.size > MAX_ROWS) Text(stringResource(R.string.traffic_more_hidden, rows.size - MAX_ROWS), style = MaterialTheme.typography.bodySmall)
            }
        }

        SectionTitle(stringResource(R.string.traffic_retention))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
            TrafficPanel.RETENTION_CHOICES.forEach { days ->
                FilterChip(
                    selected = retention == days,
                    onClick = { panel.setRetentionDays(days) },
                    label = { Text(stringResource(R.string.traffic_days, days)) },
                    modifier = Modifier.testTag(TrafficTags.RETENTION_PREFIX + days),
                )
            }
        }
        SectionTitle(stringResource(R.string.traffic_data))
        Text(stringResource(R.string.traffic_export_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = { share(true) }, Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).testTag(TrafficTags.EXPORT_REDUCED)) {
            Text(stringResource(R.string.traffic_export_reduced))
        }
        OutlinedButton(onClick = { share(false) }, Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).testTag(TrafficTags.EXPORT_FULL)) {
            Text(stringResource(R.string.traffic_export_full))
        }
        OutlinedButton(onClick = { confirmDelete = true }, Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).testTag(TrafficTags.DELETE)) {
            Text(stringResource(R.string.traffic_delete))
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.traffic_delete_title)) },
            text = { Text(stringResource(R.string.traffic_delete_body)) },
            confirmButton = {
                TextButton(onClick = { panel.deleteAll(); snapshot = TrafficSnapshot.EMPTY; confirmDelete = false }, modifier = Modifier.testTag(TrafficTags.DELETE_CONFIRM)) {
                    Text(stringResource(R.string.traffic_delete_confirm))
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.traffic_cancel)) } },
        )
    }
}

@Composable
private fun RowItem(row: TrafficRow) {
    Column(Modifier.fillMaxWidth().testTag(TrafficTags.ROW), verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
        Text(row.title, style = MaterialTheme.typography.titleSmall)
        Text(row.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        row.confidence?.let {
            when (it) {
                Attribution.CONFIRMED -> StatusLabel(stringResource(R.string.traffic_conf_confirmed), StatusTone.HEALTHY)
                Attribution.BEST_EFFORT -> StatusLabel(stringResource(R.string.traffic_conf_best_effort), StatusTone.WARNING)
                Attribution.UNKNOWN -> StatusLabel(stringResource(R.string.traffic_conf_unknown), StatusTone.INACTIVE)
            }
        }
    }
}
