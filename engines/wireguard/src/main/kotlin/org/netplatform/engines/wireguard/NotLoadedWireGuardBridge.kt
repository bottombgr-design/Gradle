package org.netplatform.engines.wireguard


/**
 * Stands in for the native library until it is built and bundled. It reports itself as not
 * loaded, so the backend is unavailable and refuses to start. Every other call fails closed.
 */
object NotLoadedWireGuardBridge : NativeWireGuardBridge {
    override val isLoaded: Boolean = false
    override val nativeVersion: String? = null

    override fun turnOn(uapiConfig: String, mtu: Int): BridgeResult =
        BridgeResult.Failed(BridgeError.INTERNAL, "The native WireGuard library is not loaded")

    override fun turnOff(handle: Int) = Unit
    override fun socketDescriptors(handle: Int): Pair<Int, Int> = -1 to -1
    override fun currentConfig(handle: Int): String? = null
    override fun writeToTunnel(handle: Int, packet: ByteArray, length: Int): Boolean = false
    override fun readFromTunnel(handle: Int, buffer: ByteArray, timeoutMillis: Long): Int = -1
}
