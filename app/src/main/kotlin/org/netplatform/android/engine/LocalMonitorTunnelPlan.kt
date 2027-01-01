package org.netplatform.android.engine

import android.os.ParcelFileDescriptor
import java.net.DatagramSocket
import java.net.Socket
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.netplatform.core.common.EngineTunResult
import org.netplatform.core.common.IpPrefix
import org.netplatform.core.common.TunConfig
import org.netplatform.core.vpnservice.DispatchingPlanResult
import org.netplatform.core.vpnservice.EngineStartResult
import org.netplatform.core.vpnservice.EngineTunnelPlan
import org.netplatform.core.vpnservice.TunnelServices
import org.netplatform.engines.local.LocalForwarder

/**
 * Local Monitor: the tunnel captures only the destinations the person chose, and a forwarder on
 * this device relays their UDP and TCP traffic over the normal network. There is no remote gateway and no
 * encryption, and the product never presents it as protection. Other protocols are dropped.
 */
class LocalMonitorTunnelPlan private constructor(override val tunConfig: TunConfig) : EngineTunnelPlan {
    private val mutex = Mutex()
    private var forwarder: LocalForwarder? = null
    private var stopped = false

    /** Counters for diagnostics and tests; null before the tunnel started. */
    fun tcpStats() = forwarder?.tcpStats()
    fun udpStats() = forwarder?.udpStats()

    // The forwarder does not look at source addresses.
    override val sourceAddressMatters: Boolean get() = false

    override suspend fun start(services: TunnelServices): EngineStartResult = mutex.withLock {
        if (stopped) return EngineStartResult.Failed("The tunnel was stopped before the forwarder started")
        val f = LocalForwarder(
            tunConfig.mtu,
            protectUdp = { s -> protectSocket(services, s) },
            protectTcp = { s -> protectSocket(services, s) },
        )
        forwarder = f
        EngineStartResult.Started(f)
    }

    override suspend fun stop() = mutex.withLock {
        stopped = true
        forwarder?.close()
        forwarder = null
    }

    private fun protectSocket(services: TunnelServices, socket: DatagramSocket): Boolean = try {
        // The duplicate refers to the same socket, so protecting it protects the socket.
        ParcelFileDescriptor.fromDatagramSocket(socket).use { services.protect(it.fd) }
    } catch (_: Exception) {
        false // could not protect it: the connection is refused rather than sent unprotected
    }

    private fun protectSocket(services: TunnelServices, socket: Socket): Boolean = try {
        ParcelFileDescriptor.fromSocket(socket).use { services.protect(it.fd) }
    } catch (_: Exception) {
        false // could not protect it: the connection is refused rather than sent unprotected
    }

    companion object {
        /** A private benchmarking address: it is not routed on the internet and rarely used on a LAN. */
        private val ADDRESS = IpPrefix.parse("198.18.0.2/32")!!
        private const val MTU = 1400

        fun create(routes: List<IpPrefix>): DispatchingPlanResult = when (val tun = TunConfig.forEngine(MTU, listOf(ADDRESS), routes)) {
            is EngineTunResult.Rejected -> DispatchingPlanResult.Rejected(tun.reason)
            is EngineTunResult.Ready -> DispatchingPlanResult.Ready(LocalMonitorTunnelPlan(tun.config), emptyList())
        }
    }
}
