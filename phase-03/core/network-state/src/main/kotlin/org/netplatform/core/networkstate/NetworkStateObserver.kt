package org.netplatform.core.networkstate

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.netplatform.core.common.NetworkCandidate
import org.netplatform.core.common.NetworkSelection
import org.netplatform.core.common.NetworkSnapshot

/**
 * The one network listener of the process. Callers pair [start] with [stop]; the platform
 * callback is registered while at least one caller holds it.
 *
 * Our own VPN network is excluded, so the result is always a candidate underlying network.
 */
class NetworkStateObserver private constructor(context: Context) {
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val lock = Any()
    private val networks = HashMap<Network, NetworkCandidate>()
    private var holders = 0

    private val _snapshot = MutableStateFlow<NetworkSnapshot?>(null)
    private val _underlying = MutableStateFlow<Network?>(null)

    /** Null until the first platform callback has arrived. Then it is never null again. */
    val snapshot: StateFlow<NetworkSnapshot?> = _snapshot

    /** The network that tunnel traffic should use, or null when there is none. */
    val underlyingNetwork: StateFlow<Network?> = _underlying

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = update(network, capabilities = null)

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
            update(network, capabilities)

        override fun onLost(network: Network) {
            synchronized(lock) {
                networks.remove(network)
                publish()
            }
        }
    }

    fun start() {
        synchronized(lock) {
            if (holders++ > 0) return
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            connectivity.registerNetworkCallback(request, callback)
            // The platform reports existing networks right after registering.
            publish()
        }
    }

    fun stop() {
        synchronized(lock) {
            check(holders > 0) { "stop() without start()" }
            if (--holders > 0) return
            connectivity.unregisterNetworkCallback(callback)
            networks.clear()
            _snapshot.value = null
            _underlying.value = null
        }
    }

    private fun update(network: Network, capabilities: NetworkCapabilities?) {
        synchronized(lock) {
            val previous = networks[network]
            networks[network] = if (capabilities != null) {
                NetworkCandidate(
                    id = network.networkHandle,
                    type = NetworkSelection.classify(
                        wifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                        cellular = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
                        ethernet = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
                    ),
                    validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
                )
            } else {
                // Capabilities follow in onCapabilitiesChanged. Until then, nothing is claimed.
                previous ?: NetworkCandidate(network.networkHandle, org.netplatform.core.common.NetworkType.OTHER, false)
            }
            publish()
        }
    }

    // Callers hold [lock].
    private fun publish() {
        val chosen = NetworkSelection.selectUnderlying(networks.values)
        _snapshot.value = NetworkSelection.snapshotOf(chosen)
        _underlying.value = chosen?.let { pick -> networks.keys.firstOrNull { it.networkHandle == pick.id } }
    }

    companion object {
        @Volatile
        private var instance: NetworkStateObserver? = null

        fun getInstance(context: Context): NetworkStateObserver =
            instance ?: synchronized(this) {
                instance ?: NetworkStateObserver(context).also { instance = it }
            }
    }
}
