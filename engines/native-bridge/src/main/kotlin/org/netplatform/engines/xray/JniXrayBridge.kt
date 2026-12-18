package org.netplatform.engines.xray

/**
 * The real [NativeXrayBridge]: JNI into libnpengines.so, the same library the WireGuard bridge
 * loads (one Go runtime per process, D-023). The native function names are fixed by the C symbols
 * in native/engines/lib/jni.c.
 */
object JniXrayBridge : NativeXrayBridge {
    private val loaded: Boolean = try {
        System.loadLibrary("npengines")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    override val isLoaded: Boolean get() = loaded

    override fun start(config: String, mtu: Int, callbacks: XrayCallbacks): XrayStartResult {
        if (!loaded) return XrayStartResult.Failed(NativeXrayBridge.ERR_INTERNAL, "The native library is not loaded")
        val code = nativeStart(config, mtu, callbacks)
        return if (code > 0) {
            XrayStartResult.Started(code)
        } else {
            XrayStartResult.Failed(code, nativeLastError() ?: "The Xray engine could not start")
        }
    }

    override fun stop(handle: Int) {
        if (loaded) nativeStop(handle)
    }

    override fun send(handle: Int, packet: ByteArray, length: Int): Boolean =
        loaded && nativeSend(handle, packet, length)

    override fun receive(handle: Int, buffer: ByteArray, timeoutMillis: Long): Int =
        if (loaded) nativeReceive(handle, buffer, timeoutMillis.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()) else -1

    override fun statistics(handle: Int): String? = if (loaded) nativeStats(handle) else null

    private external fun nativeStart(config: String, mtu: Int, callbacks: XrayCallbacks): Int
    private external fun nativeLastError(): String?
    private external fun nativeStop(handle: Int)
    private external fun nativeSend(handle: Int, packet: ByteArray, length: Int): Boolean
    private external fun nativeReceive(handle: Int, buffer: ByteArray, timeoutMs: Int): Int
    private external fun nativeStats(handle: Int): String?
}
