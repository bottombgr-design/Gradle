package org.netplatform.engines.wireguard


import org.netplatform.core.engineapi.IpPacketPort

enum class BridgeError { INVALID_CONFIGURATION, TUNNEL_FAILURE, PROTECT_FAILED, INTERNAL }

sealed interface BridgeResult {
    data class Started(val handle: Int) : BridgeResult
    data class Failed(val error: BridgeError, val detail: String) : BridgeResult
}

/**
 * Called by the native side, on its own threads. [protect] runs before each UDP socket binds;
 * answering false makes the native side refuse to use the socket and fail the start.
 */
interface NativeCallbacks {
    fun protect(fd: Int): Boolean

    /** level: 0 verbose, 1 error. */
    fun log(level: Int, message: String)
}

/**
 * What the native wireguard-go wrapper provides (native/wireguard). The Go side implements a
 * tun device that exchanges packets with [writeToTunnel] and [readFromTunnel] instead of owning
 * a file descriptor, so the dispatcher stays the only owner of the system tunnel
 * (DECISIONS.md D-016, option C).
 */
interface NativeWireGuardBridge {
    /** False if the native library could not be loaded. */
    val isLoaded: Boolean
    val nativeVersion: String?

    /** On [BridgeResult.Failed] the native side has already released everything it opened. */
    fun turnOn(uapiConfig: String, mtu: Int, callbacks: NativeCallbacks): BridgeResult
    fun turnOff(handle: Int)

    /** Statistics lines only (bytes, handshake time). The native side never returns key material. */
    fun statistics(handle: Int): String?

    fun writeToTunnel(handle: Int, packet: ByteArray, length: Int): Boolean
    fun readFromTunnel(handle: Int, buffer: ByteArray, timeoutMillis: Long): Int
}

/** Exempts a socket from the VPN by descriptor (`VpnService.protect(int)`). */
fun interface DescriptorProtector {
    fun protect(fd: Int): Boolean
}

/** Turns a host name into IP literals, outside the tunnel. Null means resolution failed. */
fun interface EndpointResolver {
    suspend fun resolve(host: String): List<String>?
}

/** Adapts a bridge handle to the dispatcher's packet port. */
internal class BridgePacketPort(private val bridge: NativeWireGuardBridge, private val handle: Int) : IpPacketPort {
    override fun send(packet: ByteArray, length: Int) = bridge.writeToTunnel(handle, packet, length)
    override fun receive(buffer: ByteArray, timeoutMillis: Long) = bridge.readFromTunnel(handle, buffer, timeoutMillis)
}
