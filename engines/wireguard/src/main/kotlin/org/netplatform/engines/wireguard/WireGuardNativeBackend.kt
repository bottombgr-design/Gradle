package org.netplatform.engines.wireguard


import org.netplatform.core.common.IpLiteral
import org.netplatform.core.engineapi.DescriptorProtector
import org.netplatform.core.engineapi.EndpointResolver
import org.netplatform.core.engineapi.EngineAvailability
import org.netplatform.core.engineapi.EngineError
import org.netplatform.core.engineapi.EngineErrorCode
import org.netplatform.core.engineapi.EngineLog
import org.netplatform.core.engineapi.EngineResult
import org.netplatform.core.engineapi.EngineStatistics
import org.netplatform.core.engineapi.IpPacketPort
import org.netplatform.core.engineapi.LogLevel
import org.netplatform.core.engineapi.UnavailableReason

/**
 * Runs WireGuard through a [NativeWireGuardBridge]. It checks what it can: endpoints are
 * resolved before the tunnel starts, every socket the engine opens is protected before it
 * binds (the native side refuses to start otherwise), and failures never leave a half-started
 * engine behind.
 */
class WireGuardNativeBackend(
    private val bridge: NativeWireGuardBridge,
    private val resolver: EndpointResolver,
    private val protector: DescriptorProtector,
    val log: EngineLog = EngineLog(),
    private val clock: () -> Long = System::currentTimeMillis,
) : WireGuardBackend {
    private val lock = Any()
    private var handle: Int? = null

    override val engineVersion: String? get() = bridge.nativeVersion

    override fun availability(): EngineAvailability =
        if (bridge.isLoaded) {
            EngineAvailability.Available
        } else {
            EngineAvailability.Unavailable(UnavailableReason.NATIVE_BACKEND_NOT_INTEGRATED, "The native WireGuard library is not loaded")
        }

    /** Valid only while started. The dispatcher uses it to move packets. */
    val packetPort: IpPacketPort?
        get() = synchronized(lock) { handle?.let { BridgePacketPort(bridge, it) } }

    override suspend fun start(profile: WireGuardProfile): EngineResult<Unit> {
        val secrets = WireGuardUapi.secretHex(profile) + profile.secretValues()
        fun fail(code: EngineErrorCode, message: String): EngineResult.Failure {
            log.add(LogLevel.ERROR, SOURCE, "Start failed ($code): $message", secrets)
            return EngineResult.Failure(EngineError.of(code, message, secrets))
        }

        if (!bridge.isLoaded) return fail(EngineErrorCode.BACKEND_UNAVAILABLE, "The native WireGuard library is not loaded")
        synchronized(lock) {
            if (handle != null) return fail(EngineErrorCode.INVALID_STATE, "Already started")
        }
        val endpoints = mutableMapOf<Int, String>()
        profile.peers.forEachIndexed { index, peer ->
            val endpoint = peer.endpoint ?: return@forEachIndexed
            val literal = if (IpLiteral.isIp(endpoint.host)) {
                listOf(endpoint.host)
            } else {
                resolver.resolve(endpoint.host)?.filter(IpLiteral::isIp)
            }
            val ip = literal?.firstOrNull() ?: return fail(EngineErrorCode.DNS_FAILURE, "Could not resolve a peer endpoint")
            endpoints[index] = if (':' in ip) "[$ip]:${endpoint.port}" else "$ip:${endpoint.port}"
        }

        val callbacks = object : NativeCallbacks {
            // Runs on native threads, before the socket binds. A false answer fails the start.
            override fun protect(fd: Int): Boolean = protector.protect(fd)

            override fun log(level: Int, message: String) {
                log.add(if (level >= 1) LogLevel.ERROR else LogLevel.DEBUG, SOURCE, "native: $message", secrets)
            }
        }
        val started = bridge.turnOn(
            WireGuardUapi.build(profile, endpoints),
            profile.iface.mtu ?: DEFAULT_MTU,
            callbacks,
        )
        val newHandle = when (started) {
            is BridgeResult.Started -> started.handle
            is BridgeResult.Failed -> return fail(
                when (started.error) {
                    BridgeError.INVALID_CONFIGURATION -> EngineErrorCode.INVALID_CONFIGURATION
                    BridgeError.TUNNEL_FAILURE -> EngineErrorCode.RESOURCE_LIMIT
                    // An unprotected socket would send its own packets back into the tunnel.
                    BridgeError.PROTECT_FAILED -> EngineErrorCode.INTERNAL
                    BridgeError.INTERNAL -> EngineErrorCode.INTERNAL
                },
                started.detail,
            )
        }
        synchronized(lock) { handle = newHandle }
        log.add(LogLevel.INFO, SOURCE, "Tunnel started")
        return EngineResult.Success(Unit)
    }

    override suspend fun stop(): EngineResult<Unit> {
        val current = synchronized(lock) { handle.also { handle = null } }
        current?.let(bridge::turnOff)
        if (current != null) log.add(LogLevel.INFO, SOURCE, "Tunnel stopped")
        return EngineResult.Success(Unit)
    }

    override fun statistics(): EngineStatistics? {
        val current = synchronized(lock) { handle } ?: return null
        val text = bridge.statistics(current) ?: return null
        val stats = WireGuardUapi.parseStatistics(text, clock())
        return EngineStatistics(stats.receivedBytes, stats.sentBytes, stats.lastHandshakeAtMillis)
    }

    private companion object {
        const val DEFAULT_MTU = 1420
        const val SOURCE = "wireguard"
    }
}
