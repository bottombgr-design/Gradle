package org.netplatform.android

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.netplatform.android.app.NetworkPlatformApp
import org.netplatform.android.engine.WireGuardPlanResult
import org.netplatform.android.engine.XrayPlanResult
import org.netplatform.core.vpnservice.DispatchingPlanResult
import org.netplatform.engines.xray.XrayProfileService
import org.netplatform.engines.xray.XrayRoutesResult
import org.netplatform.android.app.ThemeViewModel
import org.netplatform.android.navigation.Destination
import org.netplatform.core.common.VpnEvent
import org.netplatform.core.common.VpnState
import org.netplatform.core.networkstate.NetworkStateObserver
import org.netplatform.core.vpnservice.EngineTunnelPlan
import org.netplatform.core.vpnservice.EngineTunnelRegistry
import org.netplatform.core.vpnservice.VpnLauncher
import org.netplatform.core.vpnservice.VpnRuntime
import org.netplatform.designsystem.theme.NetworkPlatformTheme
import org.netplatform.feature.dashboard.DashboardState

class MainActivity : ComponentActivity() {
    private val themeViewModel: ThemeViewModel by viewModels {
        viewModelFactory {
            initializer {
                val container = (application as NetworkPlatformApplication).container
                ThemeViewModel(container.themePreferences)
            }
        }
    }

    /** Held here, not in the registry, which forgets a plan after 30 seconds; consent can take longer. */
    private var pendingPlan: EngineTunnelPlan? = null

    private val networkObserver: NetworkStateObserver
        get() = (application as NetworkPlatformApplication).container.networkObserver

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            startService()
        } else {
            pendingPlan = null
            VpnRuntime.dispatch(VpnEvent.ConsentDenied)
        }
    }

    // The tunnel works without the notification, so the answer does not change what happens next.
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { requestConsent() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val themeMode by themeViewModel.themeMode.collectAsStateWithLifecycle()
            val vpn by VpnRuntime.status.collectAsStateWithLifecycle()
            val counters by VpnRuntime.counters.collectAsStateWithLifecycle()
            val failedEngines by VpnRuntime.failedEngines.collectAsStateWithLifecycle()
            val network by networkObserver.snapshot.collectAsStateWithLifecycle()
            val engines = remember { (application as NetworkPlatformApplication).container.engineRegistry.entries() }
            val systemIsDark = isSystemInDarkTheme()
            val darkTheme = themeMode?.isDark(systemIsDark) ?: systemIsDark
            var route by rememberSaveable { mutableStateOf(Destination.DASHBOARD.route) }

            // Keep system bar icons legible when the app theme differs from the system theme.
            DisposableEffect(darkTheme) {
                val barStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
                onDispose {}
            }

            NetworkPlatformTheme(darkTheme = darkTheme) {
                Surface(Modifier.fillMaxSize()) {
                    themeMode?.let { mode ->
                        NetworkPlatformApp(
                            current = Destination.fromRoute(route),
                            onNavigate = { route = it.route },
                            themeMode = mode,
                            onSelectTheme = themeViewModel::select,
                            dashboard = DashboardState(vpn, counters, network),
                            engines = engines,
                            wireGuard = (application as NetworkPlatformApplication).container.wireGuardProfileService,
                            wireGuardLog = (application as NetworkPlatformApplication).container.wireGuardLog,
                            xray = (application as NetworkPlatformApplication).container.xrayProfileService,
                            xrayLog = (application as NetworkPlatformApplication).container.xrayLog,
                            onToggleVpn = ::toggleVpn,
                            onConnectWireGuard = ::connectWireGuard,
                            onConnectXray = ::connectXray,
                            failedEngines = failedEngines,
                            onConnectCombined = ::connectCombined,
                            onConnectLocal = ::connectLocal,
                            traffic = (application as NetworkPlatformApplication).container.trafficController,
                        )
                    }
                }
            }
        }
    }

    // One platform listener serves the dashboard, and only while the screen is visible.
    override fun onStart() {
        super.onStart()
        networkObserver.start()
    }

    override fun onStop() {
        networkObserver.stop()
        super.onStop()
    }

    private fun toggleVpn() {
        when (VpnRuntime.status.value.state) {
            VpnState.STARTING, VpnState.STOPPING -> Unit
            VpnState.RUNNING -> VpnLauncher.stop(this)
            VpnState.STOPPED, VpnState.FAILED -> {
                pendingPlan = null
                startVpnFlow()
            }
        }
    }

    /** Returns null when the connection is being started, else a message for the user. */
    private suspend fun connectWireGuard(profileId: String): String? {
        val state = VpnRuntime.status.value.state
        if (state != VpnState.STOPPED && state != VpnState.FAILED) return getString(R.string.connect_busy)
        val container = (application as NetworkPlatformApplication).container
        // Decrypts the profile, so it stays off the main thread.
        return when (val result = withContext(Dispatchers.IO) { container.wireGuardPlan(profileId) }) {
            is WireGuardPlanResult.Rejected -> result.reason
            is WireGuardPlanResult.Ready -> {
                pendingPlan = result.plan
                startVpnFlow()
                null
            }
        }
    }

    /** Returns null when the connection is being started, else a message for the user. */
    private suspend fun connectXray(profileId: String, routesText: String): String? {
        val state = VpnRuntime.status.value.state
        if (state != VpnState.STOPPED && state != VpnState.FAILED) return getString(R.string.connect_busy)
        val routes = when (val parsed = XrayProfileService.parseRoutes(routesText)) {
            is XrayRoutesResult.Invalid -> return parsed.message
            is XrayRoutesResult.Parsed -> parsed.routes
        }
        val container = (application as NetworkPlatformApplication).container
        // Decrypts the profile, so it stays off the main thread.
        return when (val result = withContext(Dispatchers.IO) { container.xrayPlan(profileId, routes) }) {
            is XrayPlanResult.Rejected -> result.reason
            is XrayPlanResult.Ready -> {
                pendingPlan = result.plan
                startVpnFlow()
                null
            }
        }
    }

    /** Returns null when the connection is being started, else a message for the user. */
    private suspend fun connectCombined(wireGuardId: String, xrayId: String, routesText: String): String? {
        val state = VpnRuntime.status.value.state
        if (state != VpnState.STOPPED && state != VpnState.FAILED) return getString(R.string.connect_busy)
        val routes = when (val parsed = XrayProfileService.parseRoutes(routesText)) {
            is XrayRoutesResult.Invalid -> return parsed.message
            is XrayRoutesResult.Parsed -> parsed.routes
        }
        val container = (application as NetworkPlatformApplication).container
        // Decrypts both profiles, so it stays off the main thread.
        val result = withContext(Dispatchers.IO) { container.multiEnginePlan(wireGuardId, xrayId, routes) }
        return when (result) {
            is DispatchingPlanResult.Rejected -> result.reason
            is DispatchingPlanResult.Ready -> {
                pendingPlan = result.plan
                startVpnFlow()
                null
            }
        }
    }

    private suspend fun connectLocal(routesText: String): String? {
        val state = VpnRuntime.status.value.state
        if (state != VpnState.STOPPED && state != VpnState.FAILED) return getString(R.string.connect_busy)
        val routes = when (val parsed = XrayProfileService.parseRoutes(routesText)) {
            is XrayRoutesResult.Invalid -> return parsed.message
            is XrayRoutesResult.Parsed -> parsed.routes
        }
        val container = (application as NetworkPlatformApplication).container
        return when (val result = container.localMonitorPlan(routes)) {
            is DispatchingPlanResult.Rejected -> result.reason
            is DispatchingPlanResult.Ready -> {
                pendingPlan = result.plan
                startVpnFlow()
                null
            }
        }
    }

    // The plan goes to the service only now, after consent, so it cannot expire while a dialog is open.
    private fun startService() {
        pendingPlan?.let(EngineTunnelRegistry::submit)
        pendingPlan = null
        VpnLauncher.start(this)
    }

    // The two system dialogs must not overlap, so ask for notifications first, then consent.
    private fun startVpnFlow() {
        val needsNotificationPermission = Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsNotificationPermission) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            requestConsent()
        }
    }

    private fun requestConsent() {
        val consent = VpnLauncher.prepareIntent(this)
        if (consent == null) startService() else vpnConsent.launch(consent)
    }
}
