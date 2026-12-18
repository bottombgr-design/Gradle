package org.netplatform.engines.xray

/**
 * Called by the native side, on its own threads, before every socket Xray opens connects.
 * Answering false makes Xray refuse that socket: it is never used unprotected, so its packets
 * cannot re-enter the tunnel.
 */
interface XrayCallbacks {
    fun protect(fd: Int): Boolean
}

sealed interface XrayStartResult {
    data class Started(val handle: Int) : XrayStartResult

    /** [message] is safe to show and log: every value from the configuration has been removed. */
    data class Failed(val code: Int, val message: String) : XrayStartResult
}

/**
 * What the native Xray-core wrapper provides (native/engines). Xray runs inside the shared Go
 * library; its TUN inbound reads and writes IP packets on a socketpair, and the app keeps the
 * other end, so the dispatcher stays the only owner of the system tunnel (D-016, D-023, D-024).
 */
interface NativeXrayBridge {
    /** False if the native library could not be loaded. */
    val isLoaded: Boolean

    /** One Xray engine runs per process; a second start fails with [ERR_ALREADY_RUNNING]. */
    fun start(config: String, mtu: Int, callbacks: XrayCallbacks): XrayStartResult

    fun stop(handle: Int)

    /** Hands one IP packet to the engine. False means it was dropped (counted natively). */
    fun send(handle: Int, packet: ByteArray, length: Int): Boolean

    /** Returns the packet length, 0 on timeout, -1 when the engine is closed or the handle is invalid. */
    fun receive(handle: Int, buffer: ByteArray, timeoutMillis: Long): Int

    /** Packet and byte counters only. */
    fun statistics(handle: Int): String?

    companion object {
        const val ERR_INVALID_ARGUMENT = -1
        const val ERR_CONFIG = -2
        const val ERR_INTERNAL = -4
        const val ERR_ALREADY_RUNNING = -5
    }
}
