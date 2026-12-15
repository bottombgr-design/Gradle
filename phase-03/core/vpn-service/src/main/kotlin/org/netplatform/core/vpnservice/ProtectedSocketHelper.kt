package org.netplatform.core.vpnservice


import android.net.VpnService
import java.net.DatagramSocket
import java.net.Socket
import org.netplatform.core.common.SocketProtector
import org.netplatform.core.common.protectOrThrow
import org.netplatform.core.networkstate.NetworkStateObserver

/** Exempts the socket from the VPN, then binds it to the current underlying network if any. */
class VpnSocketProtector(private val service: VpnService) : SocketProtector {
    override fun protect(socket: Socket): Boolean = service.protect(socket)
    override fun protect(socket: DatagramSocket): Boolean = service.protect(socket)
}

class ProtectedSocketHelper(
    private val protector: SocketProtector,
    private val networks: NetworkStateObserver,
) {
    /** Throws if the socket cannot be protected. Never use a socket after that. */
    fun prepare(socket: Socket) {
        protector.protectOrThrow(socket)
        networks.underlyingNetwork.value?.bindSocket(socket)
    }

    fun prepare(socket: DatagramSocket) {
        protector.protectOrThrow(socket)
        networks.underlyingNetwork.value?.bindSocket(socket)
    }
}
