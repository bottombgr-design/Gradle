package org.netplatform.engines.xray

import java.util.UUID
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.netplatform.core.common.NetworkType
import org.netplatform.core.engineapi.AdapterContract
import org.netplatform.core.engineapi.AdapterType
import org.netplatform.core.engineapi.Confidence
import org.netplatform.core.engineapi.DiagnosticMethod
import org.netplatform.core.engineapi.DiagnosticResult
import org.netplatform.core.engineapi.EngineAdapter
import org.netplatform.core.engineapi.EngineAvailability
import org.netplatform.core.engineapi.EngineCapabilities
import org.netplatform.core.engineapi.EngineConfiguration
import org.netplatform.core.engineapi.EngineDescriptor
import org.netplatform.core.engineapi.EngineDiagnostic
import org.netplatform.core.engineapi.EngineError
import org.netplatform.core.engineapi.EngineErrorCode
import org.netplatform.core.engineapi.EngineEvent
import org.netplatform.core.engineapi.EngineFactory
import org.netplatform.core.engineapi.EngineHealth
import org.netplatform.core.engineapi.EngineResult
import org.netplatform.core.engineapi.EngineSession
import org.netplatform.core.engineapi.EngineState
import org.netplatform.core.engineapi.EngineStatistics
import org.netplatform.core.engineapi.EngineStatus
import org.netplatform.core.engineapi.HealthStatus
import org.netplatform.core.engineapi.KeepalivePower
import org.netplatform.core.engineapi.ProtocolEngine
import org.netplatform.core.engineapi.ProtocolPowerProfile
import org.netplatform.core.engineapi.Transport
import org.netplatform.core.engineapi.ValidationReport

object XrayDescriptors {
    fun descriptor(version: String?) = EngineDescriptor(XRAY_ENGINE_ID, "Xray", AdapterType.IP_TUNNEL, version)

    val capabilities = EngineCapabilities(
        adapterType = AdapterType.IP_TUNNEL,
        tunnelsIpv4 = true,
        tunnelsIpv6 = true,
        transports = setOf(Transport.TCP, Transport.UDP),
        supportsDnsConfiguration = false,
        mtuRange = XrayConfigBuilder.MIN_MTU..XrayConfigBuilder.MAX_MTU,
        notes = listOf(
            "VLESS over TCP or WebSocket, with TLS or REALITY",
            "Carries TCP and UDP; Xray's TUN inbound does not carry ICMP",
        ),
    )

    val powerProfile = ProtocolPowerProfile(
        engineId = XRAY_ENGINE_ID,
        keepalive = KeepalivePower(
            supported = false, protocolMinSeconds = null, protocolMaxSeconds = null,
            userConfigurable = false, automaticAdjustmentAllowed = false,
        ),
        minHealthCheckIntervalSeconds = 30,
        supportsDeferredDiagnostics = true,
        notes = listOf("The app sets no keepalive for Xray"),
    )

    val contract = AdapterContract(
        packetFormat = "Raw IPv4 and IPv6 packets, one per call",
        ownership = "The VPN service owns the tunnel; packets cross a datagram socketpair to Xray's TUN inbound",
        concurrency = "One Xray engine per process; the native side uses its own threads and never blocks the dispatcher",
        cancellation = "disconnect() stops Xray and closes the pair; a stopped port reports closed",
        maxQueuedPackets = 256,
        errorMapping = "Native failures map to EngineErrorCode; messages carry no configuration values",
        statistics = "Bytes to and from the engine; Xray reports no handshake time",
    )
}

class XrayEngineFactory(
    private val backend: XrayBackend = UnavailableXrayBackend,
    private val mtu: Int = DEFAULT_MTU,
    private val clock: () -> Long = System::currentTimeMillis,
) : EngineFactory {
    override val descriptor = XrayDescriptors.descriptor(backend.engineVersion)
    override val capabilities = XrayDescriptors.capabilities
    override val powerProfile = XrayDescriptors.powerProfile
    override val adapter = object : EngineAdapter {
        override val type = AdapterType.IP_TUNNEL
        override val contract = XrayDescriptors.contract
    }

    override fun availability(): EngineAvailability = backend.availability()
    override fun create(): ProtocolEngine = XrayEngine(backend, mtu, clock)

    companion object {
        const val DEFAULT_MTU = 1400
    }
}

/** Xray behind the common engine contract. Mirrors the WireGuard engine's lifecycle. */
class XrayEngine(
    private val backend: XrayBackend,
    private val mtu: Int = XrayEngineFactory.DEFAULT_MTU,
    private val clock: () -> Long = System::currentTimeMillis,
) : ProtocolEngine {
    private val lock = Any()
    private var profile: XrayProfile? = null
    private var session: EngineSession? = null
    private val _state = MutableStateFlow(EngineStatus(EngineState.UNINITIALIZED))
    private val _events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override val descriptor = XrayDescriptors.descriptor(backend.engineVersion)
    override val capabilities = XrayDescriptors.capabilities
    override val powerProfile = XrayDescriptors.powerProfile
    override val state: StateFlow<EngineStatus> = _state
    override val events: Flow<EngineEvent> = _events.asSharedFlow()

    private fun set(status: EngineStatus) {
        _state.value = status
        _events.tryEmit(EngineEvent.StateChanged(clock(), status))
    }

    private fun secrets() = profile?.let { it.secretValues() + listOfNotNull(it.reality?.publicKey) }.orEmpty()

    private fun failure(code: EngineErrorCode, message: String) =
        EngineResult.Failure(EngineError.of(code, message, secrets()))

    override suspend fun initialize(): EngineResult<Unit> = synchronized(lock) {
        when (val availability = backend.availability()) {
            EngineAvailability.Available -> {
                if (_state.value.state == EngineState.UNINITIALIZED || _state.value.state == EngineState.UNAVAILABLE) {
                    set(EngineStatus(EngineState.READY))
                }
                EngineResult.Success(Unit)
            }
            is EngineAvailability.Unavailable -> {
                set(EngineStatus(EngineState.UNAVAILABLE))
                failure(EngineErrorCode.BACKEND_UNAVAILABLE, availability.detail)
            }
        }
    }

    override fun validateConfiguration(configuration: EngineConfiguration): ValidationReport {
        val p = configuration as? XrayProfile ?: return ValidationReport(listOf("Not an Xray profile"), emptyList())
        return ValidationReport(
            errors = XrayValidator.errors(p).map { it.message },
            warnings = XrayValidator.warnings(p).map { it.message },
        )
    }

    override suspend fun prepare(configuration: EngineConfiguration): EngineResult<Unit> = synchronized(lock) {
        val current = _state.value.state
        if (current == EngineState.UNAVAILABLE) return failure(EngineErrorCode.BACKEND_UNAVAILABLE, "The Xray backend is unavailable")
        if (current == EngineState.UNINITIALIZED || current == EngineState.CONNECTING ||
            current == EngineState.CONNECTED || current == EngineState.DISCONNECTING
        ) {
            return failure(EngineErrorCode.INVALID_STATE, "Cannot prepare in state $current")
        }
        val report = validateConfiguration(configuration)
        if (!report.isValid) return failure(EngineErrorCode.INVALID_CONFIGURATION, report.errors.joinToString("; "))
        profile = configuration as XrayProfile
        set(EngineStatus(EngineState.PREPARED))
        EngineResult.Success(Unit)
    }

    override suspend fun connect(): EngineResult<EngineSession> {
        val ready = synchronized(lock) {
            val p = profile
            if (_state.value.state != EngineState.PREPARED || p == null) {
                return failure(EngineErrorCode.INVALID_STATE, "Prepare a profile before connecting")
            }
            set(EngineStatus(EngineState.CONNECTING))
            p
        }
        return when (val result = backend.start(ready, mtu)) {
            is EngineResult.Success -> synchronized(lock) {
                val s = EngineSession(UUID.randomUUID().toString(), XRAY_ENGINE_ID, ready.profileId, clock())
                session = s
                set(EngineStatus(EngineState.CONNECTED))
                EngineResult.Success(s)
            }
            is EngineResult.Failure -> synchronized(lock) {
                val error = EngineError.of(result.error.code, result.error.message, secrets(), result.error.retryable)
                set(EngineStatus(EngineState.FAILED, error))
                EngineResult.Failure(error)
            }
        }
    }

    override suspend fun disconnect(): EngineResult<Unit> {
        synchronized(lock) {
            val s = _state.value.state
            if (s != EngineState.CONNECTED && s != EngineState.CONNECTING && s != EngineState.FAILED) {
                return EngineResult.Success(Unit)
            }
            set(EngineStatus(EngineState.DISCONNECTING))
        }
        val result = backend.stop()
        synchronized(lock) {
            session = null
            set(EngineStatus(if (profile != null) EngineState.PREPARED else EngineState.READY))
        }
        return result
    }

    /** Xray reports no handshake, and packets coming back prove nothing about the server, so health is UNKNOWN. */
    override suspend fun healthCheck(): EngineResult<EngineHealth> {
        val now = clock()
        if (_state.value.state != EngineState.CONNECTED) {
            return EngineResult.Success(EngineHealth(HealthStatus.NOT_CONNECTED, "Not connected", now))
        }
        return EngineResult.Success(
            EngineHealth(HealthStatus.UNKNOWN, "Xray reports no handshake; use a connection test to check the server", now),
        )
    }

    override fun collectStatistics(): EngineStatistics? =
        if (_state.value.state == EngineState.CONNECTED) backend.statistics() else null

    override suspend fun runDiagnostics(): List<EngineDiagnostic> {
        val now = clock()
        val p = profile
        fun diagnostic(method: DiagnosticMethod, result: DiagnosticResult, confidence: Confidence, detail: String, code: EngineErrorCode? = null) =
            EngineDiagnostic(
                timestampMillis = now, networkType = null as NetworkType?, endpoint = null, protocol = "Xray",
                transport = Transport.TCP, method = method, result = result, latencyMillis = null, errorCategory = code,
                confidence = confidence, engineVersion = backend.engineVersion, tunnelled = null, detail = detail,
            )
        if (p == null) {
            return listOf(diagnostic(DiagnosticMethod.CONFIG_VALIDATION, DiagnosticResult.NOT_RUN, Confidence.UNKNOWN, "No profile is prepared"))
        }
        val errors = XrayValidator.errors(p)
        return listOf(
            diagnostic(
                DiagnosticMethod.CONFIG_VALIDATION,
                if (errors.isEmpty()) DiagnosticResult.PASSED else DiagnosticResult.FAILED,
                Confidence.CONFIRMED,
                if (errors.isEmpty()) "Profile is well formed. This does not show that the server is reachable." else errors.joinToString("; ") { it.message },
                if (errors.isEmpty()) null else EngineErrorCode.INVALID_CONFIGURATION,
            ),
        )
    }

    override suspend fun release() {
        disconnect()
        synchronized(lock) {
            profile = null
            set(EngineStatus(EngineState.UNINITIALIZED))
        }
    }
}
