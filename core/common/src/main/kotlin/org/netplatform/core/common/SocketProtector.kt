package org.netplatform.core.common


import java.io.IOException
import java.net.DatagramSocket
import java.net.Socket

/** Exempts a socket from the VPN, so that engine traffic is not captured again. */
interface SocketProtector {
    fun protect(socket: Socket): Boolean
    fun protect(socket: DatagramSocket): Boolean
}

class SocketProtectionException(message: String) : IOException(message)

/** A socket that could not be protected must not be used: it would loop into the tunnel. */
fun SocketProtector.protectOrThrow(socket: Socket) {
    if (!protect(socket)) throw SocketProtectionException("Could not protect TCP socket")
}

fun SocketProtector.protectOrThrow(socket: DatagramSocket) {
    if (!protect(socket)) throw SocketProtectionException("Could not protect UDP socket")
}
