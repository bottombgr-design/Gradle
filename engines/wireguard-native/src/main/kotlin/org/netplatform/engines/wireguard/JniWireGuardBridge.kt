package org.netplatform.engines.wireguard


/**
 * The real [NativeWireGuardBridge]: JNI into libnpengines.so (wireguard-go, built from
 * native/engines). If the library is missing for this ABI it reports [isLoaded] = false and
 * every start fails closed.
 *
 * The native function names are fixed by the C symbols in native/engines/lib/jni.c.
 */
object JniWireGuardBridge : NativeWireGuardBridge {
    private val loaded: Boolean by lazy {
        try {
            System.loadLibrary("npengines")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    override val isLoaded: Boolean get() = loaded

    override val nativeVersion: String? get() = if (loaded) nativeVersion() else null

    override fun turnOn(uapiConfig: String, mtu: Int, callbacks: NativeCallbacks): BridgeResult {
        if (!loaded) return BridgeResult.Failed(BridgeError.INTERNAL, "The native WireGuard library is not loaded")
        val result = nativeTurnOn(uapiConfig, mtu, callbacks)
        return when {
            result > 0 -> BridgeResult.Started(result)
            result == ERR_CONFIG -> BridgeResult.Failed(BridgeError.INVALID_CONFIGURATION, "The WireGuard configuration was rejected")
            result == ERR_PROTECT -> BridgeResult.Failed(BridgeError.PROTECT_FAILED, "A WireGuard socket could not be protected from the VPN")
            else -> BridgeResult.Failed(BridgeError.INTERNAL, "The native WireGuard library failed to start (code $result)")
        }
    }

    override fun turnOff(handle: Int) {
        if (loaded) nativeTurnOff(handle)
    }

    override fun statistics(handle: Int): String? = if (loaded) nativeStats(handle) else null

    override fun writeToTunnel(handle: Int, packet: ByteArray, length: Int): Boolean =
        loaded && nativeWrite(handle, packet, length)

    override fun readFromTunnel(handle: Int, buffer: ByteArray, timeoutMillis: Long): Int =
        if (loaded) nativeRead(handle, buffer, timeoutMillis.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()) else -1

    private const val ERR_CONFIG = -2
    private const val ERR_PROTECT = -3

    private external fun nativeVersion(): String?
    private external fun nativeTurnOn(uapi: String, mtu: Int, callbacks: NativeCallbacks): Int
    private external fun nativeTurnOff(handle: Int)
    private external fun nativeWrite(handle: Int, packet: ByteArray, length: Int): Boolean
    private external fun nativeRead(handle: Int, buffer: ByteArray, timeoutMillis: Int): Int
    private external fun nativeStats(handle: Int): String?
}
