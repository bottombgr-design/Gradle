package org.netplatform.engines.wireguard


import org.netplatform.core.engineapi.IpPacketPort

enum class BridgeError { INVALID_CONFIGURATION, TUNNEL_FAILURE, INTERNAL }

sealed interface BridgeResult {
    data class Started(val handle: Int) : BridgeResult
    data class Failed(val error: BridgeError, val detail: String) : BridgeResult
}

/**
 * What the native wireguard-go wrapper must provide. The Go side implements a tun device
 * that exchanges packets with [writeToTunnel] and [readFromTunnel] instead of owning a file
 * descriptor, so the dispatcher stays the only owner of the system tunnel (DECISIONS.md D-016, option C).
 * The Go library and its JNI layer are not built yet; see docs/architecture/wireguard-backend.md.
 */
interface NativeWireGuardBridge {
    /** False if the native library could not be loaded. */
    val isLoaded: Boolean
    val nativeVersion: String?

    fun turnOn(uapiConfig: String, mtu: Int): BridgeResult
    fun turnOff(handle: Int)

    /** Descriptors of the IPv4 and IPv6 UDP sockets the engine opened, or -1 when absent. */
    fun socketDescriptors(handle: Int): Pair<Int, Int>

    /** The engine's current state in the configuration protocol's "get" format, or null. */
    fun currentConfig(handle: Int): String?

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
