package org.netplatform.feature.dashboard

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.netplatform.core.common.NetworkSnapshot
import org.netplatform.core.common.NetworkType
import org.netplatform.core.common.VpnFailure
import org.netplatform.core.common.VpnState
import org.netplatform.core.common.VpnStatus
import org.netplatform.core.tun.TunCounters
import org.netplatform.designsystem.components.EmptyState
import org.netplatform.designsystem.components.MetricCard
import org.netplatform.designsystem.components.PrimaryButton
import org.netplatform.designsystem.components.ProtocolCard
import org.netplatform.designsystem.components.ScreenColumn
import org.netplatform.designsystem.components.SectionTitle
import org.netplatform.designsystem.components.StatusCard
import org.netplatform.designsystem.components.StatusTone

/** Everything the dashboard shows. A null field means "not measured". */
data class DashboardState(
    val vpn: VpnStatus,
    val counters: TunCounters?,
    val network: NetworkSnapshot?,
)

@Composable
fun DashboardScreen(state: DashboardState, onToggleVpn: () -> Unit) {
    val unavailable = stringResource(R.string.dashboard_not_measured)
    val notBuilt = stringResource(R.string.dashboard_not_available)
    ScreenColumn(stringResource(R.string.dashboard_title)) {
        VpnCard(state, onToggleVpn)
        listOf(R.string.dashboard_monitor, R.string.dashboard_kill_switch).forEach {
            StatusCard(stringResource(it), notBuilt, StatusTone.INACTIVE)
        }
        NetworkCard(state.network)
        listOf(
            R.string.dashboard_upload,
            R.string.dashboard_download,
            R.string.dashboard_latency,
            R.string.dashboard_loss,
        ).forEach {
            MetricCard(stringResource(it), value = null, unavailableText = unavailable)
        }
        SectionTitle(stringResource(R.string.dashboard_alerts))
        EmptyState(
            stringResource(R.string.dashboard_no_alerts),
            stringResource(R.string.dashboard_no_alerts_detail),
        )
    }
}

@Composable
private fun VpnCard(state: DashboardState, onToggleVpn: () -> Unit) {
    val status = state.vpn
    val (text, tone) = when (status.state) {
        VpnState.STOPPED -> stringResource(R.string.vpn_stopped) to StatusTone.INACTIVE
        VpnState.STARTING -> stringResource(R.string.vpn_starting) to StatusTone.WARNING
        // The tunnel is up, but it protects nothing, so this is never shown as healthy.
        VpnState.RUNNING -> stringResource(R.string.vpn_running_test) to StatusTone.WARNING
        VpnState.STOPPING -> stringResource(R.string.vpn_stopping) to StatusTone.WARNING
        VpnState.FAILED -> stringResource(
            R.string.vpn_failed,
            stringResource(status.failure?.messageRes() ?: R.string.failure_unexpected),
        ) to StatusTone.FAILURE
    }
    val counters = state.counters
    val detail = if (status.state == VpnState.RUNNING && counters != null) {
        stringResource(R.string.vpn_packets, counters.validPackets, counters.invalidPackets)
    } else {
        stringResource(R.string.vpn_test_explanation)
    }
    val busy = status.state == VpnState.STARTING || status.state == VpnState.STOPPING
    ProtocolCard(
        name = stringResource(R.string.dashboard_vpn),
        status = text,
        tone = tone,
        detail = detail,
    ) {
        PrimaryButton(
            text = stringResource(
                when (status.state) {
                    VpnState.RUNNING -> R.string.vpn_action_stop
                    VpnState.FAILED -> R.string.vpn_action_retry
                    else -> R.string.vpn_action_start
                },
            ),
            onClick = onToggleVpn,
            enabled = !busy,
        )
    }
}

@Composable
private fun NetworkCard(network: NetworkSnapshot?) {
    val title = stringResource(R.string.dashboard_network)
    if (network == null) {
        StatusCard(title, stringResource(R.string.dashboard_not_measured), StatusTone.INACTIVE)
        return
    }
    val name = stringResource(
        when (network.type) {
            NetworkType.NONE -> R.string.network_none
            NetworkType.WIFI -> R.string.network_wifi
            NetworkType.CELLULAR -> R.string.network_cellular
            NetworkType.ETHERNET -> R.string.network_ethernet
            NetworkType.OTHER -> R.string.network_other
        },
    )
    when {
        network.type == NetworkType.NONE -> StatusCard(title, name, StatusTone.WARNING)
        network.validated -> StatusCard(title, name, StatusTone.HEALTHY, detail = stringResource(R.string.network_validated))
        else -> StatusCard(title, name, StatusTone.WARNING, detail = stringResource(R.string.network_not_validated))
    }
}

private fun VpnFailure.messageRes(): Int = when (this) {
    VpnFailure.PERMISSION_DENIED -> R.string.failure_permission_denied
    VpnFailure.REVOKED -> R.string.failure_revoked
    VpnFailure.UNSUPPORTED_CONFIGURATION -> R.string.failure_configuration
    VpnFailure.TUN_ESTABLISH_FAILED -> R.string.failure_establish
    VpnFailure.TUN_IO_FAILURE -> R.string.failure_io
    VpnFailure.SERVICE_STOPPED_UNEXPECTEDLY -> R.string.failure_service_stopped
    VpnFailure.ENGINE_START_FAILED -> R.string.failure_engine_start
    VpnFailure.ENGINE_STOPPED_UNEXPECTEDLY -> R.string.failure_engine_stopped
    VpnFailure.UNEXPECTED_ERROR -> R.string.failure_unexpected
}
