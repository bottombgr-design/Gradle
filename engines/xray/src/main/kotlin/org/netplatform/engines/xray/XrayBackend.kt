package org.netplatform.engines.xray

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

/** Whatever actually runs Xray. It must work inside the app's single VpnService and create no tunnel of its own. */
interface XrayBackend {
    val engineVersion: String?
    fun availability(): EngineAvailability
    suspend fun start(profile: XrayProfile, mtu: Int): EngineResult<Unit>
    suspend fun stop(): EngineResult<Unit>
    fun statistics(): EngineStatistics?
}

object UnavailableXrayBackend : XrayBackend {
    override val engineVersion: String? = null

    override fun availability() = EngineAvailability.Unavailable(
        UnavailableReason.NATIVE_BACKEND_NOT_INTEGRATED, "No Xray backend is embedded",
    )

    override suspend fun start(profile: XrayProfile, mtu: Int): EngineResult<Unit> =
        EngineResult.Failure(EngineError.of(EngineErrorCode.BACKEND_UNAVAILABLE, availability().detail))

    override suspend fun stop(): EngineResult<Unit> = EngineResult.Success(Unit)
    override fun statistics(): EngineStatistics? = null
}

/** Adapts a started engine to the dispatcher's packet port. */
internal class XrayPacketPort(private val bridge: NativeXrayBridge, private val handle: Int) : IpPacketPort {
    override fun send(packet: ByteArray, length: Int) = bridge.send(handle, packet, length)
    override fun receive(buffer: ByteArray, timeoutMillis: Long) = bridge.receive(handle, buffer, timeoutMillis)
}

/**
 * Runs Xray through a [NativeXrayBridge]. The server name is resolved here, on the underlying
 * network, before the engine starts; the engine is given the address, so it never looks the name
 * up itself. Every socket the engine opens is offered to [protector] first and is made unusable
 * natively if the answer is no.
 */
class XrayNativeBackend(
    private val bridge: NativeXrayBridge,
    private val resolver: EndpointResolver,
    private val protector: DescriptorProtector,
    val log: EngineLog = EngineLog(),
) : XrayBackend {
    private val lock = Any()
    private var handle: Int? = null

    override val engineVersion: String? get() = if (bridge.isLoaded) XRAY_CORE_VERSION else null

    override fun availability(): EngineAvailability =
        if (bridge.isLoaded) {
            EngineAvailability.Available
        } else {
            EngineAvailability.Unavailable(UnavailableReason.NATIVE_BACKEND_NOT_INTEGRATED, "The native Xray library is not loaded")
        }

    /** Valid only while started. */
    val packetPort: IpPacketPort?
        get() = synchronized(lock) { handle?.let { XrayPacketPort(bridge, it) } }

    override suspend fun start(profile: XrayProfile, mtu: Int): EngineResult<Unit> {
        val secrets = profile.secretValues() + listOfNotNull(profile.reality?.publicKey)
        fun fail(code: EngineErrorCode, message: String): EngineResult.Failure {
            log.add(LogLevel.ERROR, SOURCE, "Start failed ($code): $message", secrets)
            return EngineResult.Failure(EngineError.of(code, message, secrets))
        }

        if (!bridge.isLoaded) return fail(EngineErrorCode.BACKEND_UNAVAILABLE, "The native Xray library is not loaded")
        synchronized(lock) { if (handle != null) return fail(EngineErrorCode.INVALID_STATE, "Already started") }

        val host = profile.server.host
        val address = if (IpLiteral.isIp(host)) {
            host
        } else {
            resolver.resolve(host)?.firstOrNull(IpLiteral::isIp)
                ?: return fail(EngineErrorCode.DNS_FAILURE, "Could not resolve the server name")
        }
        val config = try {
            XrayConfigBuilder.build(profile, mtu, address)
        } catch (_: IllegalArgumentException) {
            return fail(EngineErrorCode.INVALID_CONFIGURATION, "The profile cannot be turned into a configuration")
        }
        val callbacks = object : XrayCallbacks {
            // Runs on native threads before an outbound socket connects. A false answer makes the socket unusable.
            override fun protect(fd: Int): Boolean = protector.protect(fd)
        }
        return when (val started = bridge.start(config, mtu, callbacks)) {
            is XrayStartResult.Started -> {
                synchronized(lock) { handle = started.handle }
                log.add(LogLevel.INFO, SOURCE, "Engine started")
                EngineResult.Success(Unit)
            }
            is XrayStartResult.Failed -> fail(
                when (started.code) {
                    NativeXrayBridge.ERR_CONFIG, NativeXrayBridge.ERR_INVALID_ARGUMENT -> EngineErrorCode.INVALID_CONFIGURATION
                    NativeXrayBridge.ERR_ALREADY_RUNNING -> EngineErrorCode.INVALID_STATE
                    else -> EngineErrorCode.INTERNAL
                },
                started.message,
            )
        }
    }

    override suspend fun stop(): EngineResult<Unit> {
        val current = synchronized(lock) { handle.also { handle = null } }
        if (current != null) {
            bridge.stop(current)
            log.add(LogLevel.INFO, SOURCE, "Engine stopped")
        }
        return EngineResult.Success(Unit)
    }

    override fun statistics(): EngineStatistics? {
        val current = synchronized(lock) { handle } ?: return null
        val text = bridge.statistics(current) ?: return null
        val values = text.lineSequence().mapNotNull { line ->
            val eq = line.indexOf('=')
            if (eq <= 0) null else line.substring(0, eq) to line.substring(eq + 1).toLongOrNull()
        }.toMap()
        // From the tunnel to the server is "sent"; from the server to the tunnel is "received".
        return EngineStatistics(values["from_engine_bytes"], values["to_engine_bytes"], lastHandshakeAtMillis = null)
    }

    /** Packets the engine or the pair dropped because a queue was full or a socket was refused. */
    fun droppedAndRefused(): Long? {
        val current = synchronized(lock) { handle } ?: return null
        val text = bridge.statistics(current) ?: return null
        return text.lineSequence().sumOf { line ->
            val key = line.substringBefore('=')
            if (key.endsWith("_dropped") || key == "sockets_refused") line.substringAfter('=').toLongOrNull() ?: 0L else 0L
        }
    }

    companion object {
        /** The Xray-core version built into libnpengines.so (native/engines/go.mod). */
        const val XRAY_CORE_VERSION = "v1.260327.0"
        private const val SOURCE = "xray"
    }
}
