package org.netplatform.core.vpnservice

import android.content.Context
import android.net.ConnectivityManager
import android.os.Process
import android.system.OsConstants
import java.net.InetSocketAddress
import org.netplatform.core.engineapi.dispatch.FlowKey
import org.netplatform.core.engineapi.dispatch.FlowOwnerResolver

/**
 * Finds the app that opened a TCP or UDP flow, using the system's connection table. Only the
 * VPN app that is currently active may ask, which is why this lives next to the service. It
 * returns null when the owner is unknown (the flow is gone, or the protocol has no ports); then
 * only destination rules apply, and the flow is never sent anywhere that no rule names.
 */
class AndroidFlowOwnerResolver(context: Context) : FlowOwnerResolver {
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    override fun ownerUid(key: FlowKey): Int? {
        val protocol = when (key.protocol) {
            6 -> OsConstants.IPPROTO_TCP
            17 -> OsConstants.IPPROTO_UDP
            else -> return null
        }
        return try {
            val uid = connectivity.getConnectionOwnerUid(
                protocol,
                InetSocketAddress(key.source, key.sourcePort),
                InetSocketAddress(key.destination, key.destinationPort),
            )
            uid.takeIf { it != Process.INVALID_UID }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
