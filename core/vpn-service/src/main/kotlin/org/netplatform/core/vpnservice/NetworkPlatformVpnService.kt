package org.netplatform.core.vpnservice


import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.IOException
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.netplatform.core.common.EngineTunResult
import org.netplatform.core.common.TunConfig
import org.netplatform.core.common.VpnEvent
import org.netplatform.core.common.VpnFailure
import org.netplatform.core.common.VpnState
import org.netplatform.core.engineapi.EnginePump
import org.netplatform.core.engineapi.dispatch.Dispatcher
import org.netplatform.core.networkstate.NetworkStateObserver
import org.netplatform.core.tun.PacketSink

/**
 * The application's single VpnService. Phase 02 scope: it owns a tunnel that captures only
 * reserved test ranges, reads and counts packets, and discards them. Nothing is forwarded
 * and no traffic is protected. All lifecycle work runs on the main thread.
 */
class NetworkPlatformVpnService : VpnService() {
    private val main = Handler(Looper.getMainLooper())
    private var session: TunSession? = null
    private var scope: CoroutineScope? = null
    private var networks: NetworkStateObserver? = null
    private var lastStartId = 0
    private var plan: EngineTunnelPlan? = null

    /** Read by the tunnel reader thread. Null means no engine is ready: packets are dropped. */
    @Volatile
    private var pump: EnginePump? = null

    /** Set instead of [pump] when the plan runs several engines. */
    @Volatile
    private var dispatcher: Dispatcher? = null
    private val failedLanes = mutableSetOf<String>()

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "onCreate ${System.identityHashCode(this)}")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        Log.i(TAG, "onStartCommand ${System.identityHashCode(this)} action=${intent?.action} hasSession=${session != null} state=${VpnRuntime.status.value.state}")
        // A service started with startForegroundService must enter the foreground quickly,
        // whatever the command turns out to be.
        enterForeground()
        when (intent?.action) {
            ACTION_START, SERVICE_INTERFACE -> startTunnel()
            ACTION_STOP -> stopTunnel()
            // A restart with no command is not a user request. Do not recreate a tunnel.
            else -> if (session == null) leaveForeground()
        }
        return START_NOT_STICKY
    }

    private fun enterForeground() {
        val type = if (Build.VERSION.SDK_INT >= 34) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST
        }
        ServiceCompat.startForeground(this, ServiceNotification.ID, ServiceNotification.build(this), type)
    }

    private fun leaveForeground() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Stop only if no newer start request exists. A plain stopSelf() would destroy a service
        // that was restarted after this stop was queued (found by VpnServiceTest in CI).
        stopSelf(lastStartId)
    }

    private fun startTunnel() {
        if (session != null) return
        if (VpnRuntime.dispatch(VpnEvent.StartRequested).state != VpnState.STARTING) {
            leaveForeground()
            return
        }
        val requested = EngineTunnelRegistry.take()
        val config = requested?.tunConfig ?: TunConfig.TestRangeOnly
        // Checked here again whoever built the plan: the service never captures wide routes.
        val acceptable = if (requested == null) {
            config.capturesOnlyNarrowRanges()
        } else {
            TunConfig.forEngine(config.mtu, config.addresses, config.routes) is EngineTunResult.Ready
        }
        if (!acceptable) {
            fail(VpnFailure.UNSUPPORTED_CONFIGURATION)
            return
        }
        val descriptor = try {
            Builder()
                .setSession(getString(R.string.vpn_session_name))
                .setMtu(config.mtu)
                .setBlocking(true)
                .apply {
                    config.addresses.forEach { addAddress(it.address, it.prefixLength) }
                    config.routes.forEach { addRoute(it.address, it.prefixLength) }
                }
                .establish()
        } catch (_: SecurityException) {
            fail(VpnFailure.PERMISSION_DENIED)
            return
        } catch (_: IllegalArgumentException) {
            fail(VpnFailure.UNSUPPORTED_CONFIGURATION)
            return
        }
        if (descriptor == null) {
            // The platform returns null when VPN consent is missing or was revoked.
            fail(VpnFailure.TUN_ESTABLISH_FAILED)
            return
        }
        val newSession = TunSession(
            descriptor,
            // Without an engine, packets are discarded (Phase 02 test tunnel). With one, they go
            // to its pump; until the pump exists they are dropped, never sent anywhere else.
            PacketSink { info, buffer, length ->
                val single = pump
                if (single != null) single.uplink.onPacket(info, buffer, length) else dispatcher?.uplink?.onPacket(info, buffer, length)
            },
        ) { main.post { if (session != null) fail(VpnFailure.TUN_IO_FAILURE) } }
        session = newSession
        newSession.start()
        startBackgroundWork(newSession)
        if (requested == null) VpnRuntime.dispatch(VpnEvent.Established) else startEngine(requested, newSession)
    }

    /** The tunnel stays in STARTING until the engine is running. Packets are dropped meanwhile. */
    private fun startEngine(requested: EngineTunnelPlan, active: TunSession) {
        plan = requested
        val routes = requested.tunConfig.routes
        val services = object : TunnelServices {
            override fun protect(fd: Int): Boolean = this@NetworkPlatformVpnService.protect(fd)

            override suspend fun resolve(host: String): List<String>? {
                val network = networks?.underlyingNetwork?.value ?: return null
                return withContext(Dispatchers.IO) {
                    try {
                        network.getAllByName(host).mapNotNull { it.hostAddress }
                    } catch (_: IOException) {
                        null
                    }
                }
            }
        }
        scope?.launch {
            // Not cancellable: an engine that is half started must still be stopped below.
            val result = withContext(Dispatchers.IO + NonCancellable) { requested.start(services) }
            if (session !== active) {
                // The tunnel ended while the engine was starting.
                withContext(Dispatchers.IO + NonCancellable) { requested.stop() }
                return@launch
            }
            when (result) {
                is EngineStartResult.Started -> {
                    // With monitoring on, a one-engine tunnel runs through the dispatcher so its flows
                    // can be seen. Otherwise (or if no policy can be built) the plain pump is used.
                    val monitor = MonitorRuntime.monitor
                    val policy = if (monitor?.stats()?.enabled == true) SingleLanePolicy.forRoutes(routes) else null
                    if (policy != null) {
                        val total = 1
                        val newDispatcher = Dispatcher(
                            mapOf(SingleLanePolicy.LANE_ID to result.port), active.output, policy, AndroidFlowOwnerResolver(this@NetworkPlatformVpnService),
                            onLaneFailure = { id, _ -> main.post { if (session === active) laneFailed(id, total) } },
                        )
                        dispatcher = newDispatcher
                        newDispatcher.observer = monitor
                        newDispatcher.start()
                        VpnRuntime.dispatch(VpnEvent.Established)
                        return@launch
                    }
                    val newPump = EnginePump(result.port, active.output, {
                        main.post { if (session === active) fail(VpnFailure.ENGINE_STOPPED_UNEXPECTEDLY) }
                    })
                    pump = newPump
                    newPump.start()
                    VpnRuntime.dispatch(VpnEvent.Established)
                }
                is EngineStartResult.StartedLanes -> {
                    val total = result.lanes.size
                    val newDispatcher = Dispatcher(
                        result.lanes, active.output, result.policy, result.owners,
                        onLaneFailure = { id, _ -> main.post { if (session === active) laneFailed(id, total) } },
                    )
                    dispatcher = newDispatcher
                    // Metadata only; see MonitorRuntime. A disabled monitor ignores every call.
                    newDispatcher.observer = MonitorRuntime.monitor
                    newDispatcher.start()
                    VpnRuntime.dispatch(VpnEvent.Established)
                }
                is EngineStartResult.Failed -> {
                    Log.w(TAG, "engine start failed: ${result.message}")
                    fail(VpnFailure.ENGINE_START_FAILED)
                }
            }
        }
    }

    /**
     * One engine of several failed. The others keep running and the failed one's traffic is
     * refused by the dispatcher. Only when every engine has failed does the tunnel fail.
     */
    private fun laneFailed(id: String, total: Int) {
        Log.w(TAG, "engine failed: $id")
        failedLanes += id
        VpnRuntime.publishFailedEngines(failedLanes.toSet())
        if (failedLanes.size >= total) fail(VpnFailure.ENGINE_STOPPED_UNEXPECTEDLY)
    }

    private fun startBackgroundWork(active: TunSession) {
        val observer = NetworkStateObserver.getInstance(this).also {
            it.start()
            networks = it
        }
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = newScope
        newScope.launch {
            observer.underlyingNetwork.collect { network ->
                // An empty array means "no underlying network"; null would mean "system default".
                setUnderlyingNetworks(network?.let { arrayOf(it) } ?: emptyArray())
            }
        }
        newScope.launch {
            // Move quiet flows into the store. Does nothing while monitoring is off.
            while (true) {
                delay(MONITOR_SWEEP_MILLIS)
                try { MonitorRuntime.monitor?.sweep() } catch (e: RuntimeException) { Log.w(TAG, "monitor sweep failed") }
            }
        }
        newScope.launch {
            // Sample counters only while the UI is watching them.
            VpnRuntime.counterWatchers.collectLatest { watchers ->
                if (watchers > 0) {
                    while (true) {
                        VpnRuntime.publishCounters(active.counters.snapshot())
                        delay(COUNTER_INTERVAL_MILLIS)
                    }
                }
            }
        }
    }

    private fun stopTunnel() {
        VpnRuntime.dispatch(VpnEvent.StopRequested)
        releaseResources()
        VpnRuntime.dispatch(VpnEvent.Stopped)
        leaveForeground()
    }

    private fun fail(failure: VpnFailure) {
        Log.w(TAG, "fail $failure")
        releaseResources()
        VpnRuntime.dispatch(VpnEvent.Failed(failure))
        leaveForeground()
    }

    /** Safe to call repeatedly. */
    private fun releaseResources() {
        scope?.cancel()
        scope = null
        pump?.stop()
        pump = null
        dispatcher?.stop()
        dispatcher = null
        try { MonitorRuntime.monitor?.flush() } catch (e: RuntimeException) { Log.w(TAG, "monitor flush failed") }
        failedLanes.clear()
        VpnRuntime.publishFailedEngines(emptySet())
        networks?.stop()
        networks = null
        session?.close()
        session = null
        plan?.let { engineScope.launch { it.stop() } }
        plan = null
        VpnRuntime.publishCounters(null)
    }

    override fun onRevoke() {
        releaseResources()
        VpnRuntime.dispatch(VpnEvent.Revoked)
        super.onRevoke()
    }

    override fun onDestroy() {
        // Only this instance's own tunnel counts. The controller state is process-wide, so a
        // late onDestroy of an instance that already stopped must not fail a newer start.
        val ownedTunnel = session != null
        Log.i(TAG, "onDestroy ${System.identityHashCode(this)} ownedTunnel=$ownedTunnel state=${VpnRuntime.status.value.state}")
        releaseResources()
        if (ownedTunnel) VpnRuntime.dispatch(VpnEvent.Failed(VpnFailure.SERVICE_STOPPED_UNEXPECTEDLY))
        super.onDestroy()
    }

    companion object {
        const val TAG = "NpVpn"

        /** Outlives any one service instance so that stopping an engine is never lost. */
        private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        const val ACTION_START = "org.netplatform.android.action.START_TUNNEL"
        const val ACTION_STOP = "org.netplatform.android.action.STOP_TUNNEL"
        private const val COUNTER_INTERVAL_MILLIS = 1_000L
        private const val MONITOR_SWEEP_MILLIS = 10_000L
    }
}
