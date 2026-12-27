package org.netplatform.android.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import org.netplatform.android.R
import org.netplatform.android.navigation.AppShell
import org.netplatform.android.navigation.Destination
import org.netplatform.android.navigation.navItemTag
import org.netplatform.core.common.ThemeMode
import org.netplatform.core.engineapi.EngineAvailability
import org.netplatform.core.engineapi.RegisteredEngine
import org.netplatform.core.engineapi.EngineLog
import org.netplatform.engines.wireguard.WireGuardProfileService
import org.netplatform.feature.wireguard.WireGuardScreen
import org.netplatform.feature.xray.XrayScreen
import org.netplatform.feature.combined.CombinedScreen
import org.netplatform.feature.engines.COMBINED_ID
import org.netplatform.feature.engines.LOCAL_ID
import org.netplatform.feature.local.LocalMonitorScreen
import org.netplatform.engines.xray.XrayProfileService
import org.netplatform.designsystem.components.R as ComponentsR
import org.netplatform.designsystem.components.ScreenColumn
import org.netplatform.designsystem.theme.MinTouchTarget
import org.netplatform.designsystem.theme.Spacing
import org.netplatform.feature.applications.ApplicationsScreen
import org.netplatform.feature.dashboard.DashboardScreen
import org.netplatform.feature.dashboard.DashboardState
import org.netplatform.feature.engines.EnginesScreen
import org.netplatform.feature.rules.RulesScreen
import org.netplatform.feature.scanner.ScannerScreen
import org.netplatform.feature.settings.SettingsScreen
import org.netplatform.feature.traffic.TrafficPanel
import org.netplatform.feature.traffic.TrafficScreen

@Composable
fun NetworkPlatformApp(
    current: Destination,
    onNavigate: (Destination) -> Unit,
    themeMode: ThemeMode,
    onSelectTheme: (ThemeMode) -> Unit,
    dashboard: DashboardState,
    engines: List<RegisteredEngine>,
    wireGuard: WireGuardProfileService,
    wireGuardLog: EngineLog,
    xray: XrayProfileService,
    xrayLog: EngineLog,
    onToggleVpn: () -> Unit,
    onConnectWireGuard: suspend (String) -> String?,
    onConnectXray: suspend (String, String) -> String?,
    failedEngines: Set<String>,
    onConnectCombined: suspend (String, String, String) -> String?,
    onConnectLocal: suspend (String) -> String?,
    traffic: TrafficPanel,
) {
    val screenStates = rememberSaveableStateHolder()
    BackHandler(enabled = current.back() != null) { current.back()?.let(onNavigate) }
    AppShell(current = current, onSelect = onNavigate) {
        Column {
            current.parent?.let { parent ->
                TextButton(onClick = { onNavigate(parent) }) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(ComponentsR.drawable.ic_back), contentDescription = null)
                        Text(stringResource(if (parent == Destination.ENGINES) R.string.nav_back_to_engines else R.string.nav_back_to_more))
                    }
                }
            }
            screenStates.SaveableStateProvider(current.route) {
                when (current) {
                    Destination.DASHBOARD -> DashboardScreen(dashboard, onToggleVpn)
                    Destination.ENGINES -> EnginesScreen(engines) { id ->
                        if (id == "wireguard") onNavigate(Destination.WIREGUARD)
                        if (id == "xray") onNavigate(Destination.XRAY)
                        if (id == COMBINED_ID) onNavigate(Destination.COMBINED)
                        if (id == LOCAL_ID) onNavigate(Destination.LOCAL)
                    }
                    Destination.WIREGUARD -> WireGuardScreen(
                        service = wireGuard,
                        log = wireGuardLog,
                        backendAvailable = engines.any { it.descriptor.id.value == "wireguard" && it.availability == EngineAvailability.Available },
                        onConnect = onConnectWireGuard,
                    )
                    Destination.XRAY -> XrayScreen(
                        service = xray,
                        log = xrayLog,
                        backendAvailable = engines.any { it.descriptor.id.value == "xray" && it.availability == EngineAvailability.Available },
                        onConnect = onConnectXray,
                    )
                    Destination.COMBINED -> CombinedScreen(
                        wireGuard = wireGuard,
                        xray = xray,
                        backendReady = listOf("wireguard", "xray").all { id ->
                            engines.any { it.descriptor.id.value == id && it.availability == EngineAvailability.Available }
                        },
                        failedEngines = failedEngines,
                        onConnect = onConnectCombined,
                    )
                    Destination.LOCAL -> LocalMonitorScreen(onStart = onConnectLocal)
                    Destination.SCANNER -> ScannerScreen()
                    Destination.APPLICATIONS -> ApplicationsScreen()
                    Destination.MORE -> MoreScreen(onNavigate)
                    Destination.TRAFFIC -> TrafficScreen(traffic)
                    Destination.RULES -> RulesScreen()
                    Destination.SETTINGS -> SettingsScreen(themeMode, onSelectTheme)
                }
            }
        }
    }
}

@Composable
private fun MoreScreen(onNavigate: (Destination) -> Unit) {
    ScreenColumn(stringResource(R.string.nav_more)) {
        listOf(
            Destination.TRAFFIC to R.string.nav_traffic,
            Destination.RULES to R.string.nav_rules,
            Destination.SETTINGS to R.string.nav_settings,
        ).forEach { (destination, label) ->
            OutlinedButton(
                onClick = { onNavigate(destination) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = Spacing.small)
                    .heightIn(min = MinTouchTarget)
                    .testTag(navItemTag(destination)),
            ) {
                Text(stringResource(label))
            }
        }
    }
}
