package org.netplatform.engines.wireguard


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

object WireGuardDescriptors {
    fun descriptor(version: String?) =
        EngineDescriptor(WIREGUARD_ENGINE_ID, "WireGuard", AdapterType.IP_TUNNEL, version)

    val capabilities = EngineCapabilities(
        adapterType = AdapterType.IP_TUNNEL,
        tunnelsIpv4 = true,
        tunnelsIpv6 = true,
        transports = setOf(Transport.UDP),
        supportsDnsConfiguration = true,
        mtuRange = WireGuardValidator.MIN_MTU..WireGuardValidator.MAX_MTU,
        notes = listOf("Carries IP packets; its own transport is UDP only"),
    )

    val powerProfile = ProtocolPowerProfile(
        engineId = WIREGUARD_ENGINE_ID,
        keepalive = KeepalivePower(
            supported = true,
            protocolMinSeconds = 0,
            protocolMaxSeconds = WireGuardValidator.MAX_KEEPALIVE_SECONDS,
            userConfigurable = true,
            automaticAdjustmentAllowed = false,
        ),
        minHealthCheckIntervalSeconds = 30,
        supportsDeferredDiagnostics = true,
        notes = listOf(
            "PersistentKeepalive is set only in the profile; 25 seconds is the usual advice behind NAT",
            "The app never changes it automatically",
        ),
    )

    val contract = AdapterContract(
        packetFormat = "Raw IPv4 and IPv6 packets, one per call",
        ownership = "The VPN service owns the tunnel; the backend receives packets from the dispatcher and returns packets for it to write",
        concurrency = "One engine instance per profile; a backend may use its own threads but must not block the dispatcher",
        cancellation = "disconnect() stops the backend and drains its queues",
        maxQueuedPackets = 512,
        errorMapping = "Backend failures map to EngineErrorCode; messages are redacted",
        statistics = "Bytes in and out and last handshake time, or null when not measured",
    )
}

class WireGuardEngineFactory(
    private val backend: WireGuardBackend = UnavailableWireGuardBackend,
    private val clock: () -> Long = System::currentTimeMillis,
) : EngineFactory {
    override val descriptor = WireGuardDescriptors.descriptor(backend.engineVersion)
    override val capabilities = WireGuardDescriptors.capabilities
    override val powerProfile = WireGuardDescriptors.powerProfile
    override val adapter = object : EngineAdapter {
        override val type = AdapterType.IP_TUNNEL
        override val contract = WireGuardDescriptors.contract
    }

    override fun availability(): EngineAvailability = backend.availability()
    override fun create(): ProtocolEngine = WireGuardEngine(backend, clock)
}

/**
 * WireGuard behind the common engine contract. Without a backend it validates and stores
 * profiles but cannot connect, and says so with BACKEND_UNAVAILABLE.
 */
class WireGuardEngine(
    private val backend: WireGuardBackend,
    private val clock: () -> Long = System::currentTimeMillis,
) : ProtocolEngine {
    private val lock = Any()
    private var profile: WireGuardProfile? = null
    private var session: EngineSession? = null
    private val _state = MutableStateFlow(EngineStatus(EngineState.UNINITIALIZED))
    private val _events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override val descriptor = WireGuardDescriptors.descriptor(backend.engineVersion)
    override val capabilities = WireGuardDescriptors.capabilities
    override val powerProfile = WireGuardDescriptors.powerProfile
    override val state: StateFlow<EngineStatus> = _state
    override val events: Flow<EngineEvent> = _events.asSharedFlow()

    private fun set(status: EngineStatus) {
        _state.value = status
        _events.tryEmit(EngineEvent.StateChanged(clock(), status))
    }

    private fun failure(code: EngineErrorCode, message: String) =
        EngineResult.Failure(EngineError.of(code, message, profile?.secretValues().orEmpty()))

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
        val p = configuration as? WireGuardProfile
            ?: return ValidationReport(listOf("Not a WireGuard profile"), emptyList())
        return ValidationReport(
            errors = WireGuardValidator.errors(p).map { it.message },
            warnings = WireGuardValidator.warnings(p).map { it.message },
        )
    }

    override suspend fun prepare(configuration: EngineConfiguration): EngineResult<Unit> = synchronized(lock) {
        val current = _state.value.state
        if (current == EngineState.UNAVAILABLE) {
            return failure(EngineErrorCode.BACKEND_UNAVAILABLE, "The WireGuard backend is unavailable")
        }
        if (current == EngineState.UNINITIALIZED || current == EngineState.CONNECTING ||
            current == EngineState.CONNECTED || current == EngineState.DISCONNECTING
        ) {
            return failure(EngineErrorCode.INVALID_STATE, "Cannot prepare in state $current")
        }
        val report = validateConfiguration(configuration)
        if (!report.isValid) return failure(EngineErrorCode.INVALID_CONFIGURATION, report.errors.joinToString("; "))
        profile = configuration as WireGuardProfile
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
        return when (val result = backend.start(ready)) {
            is EngineResult.Success -> synchronized(lock) {
                val s = EngineSession(UUID.randomUUID().toString(), WIREGUARD_ENGINE_ID, ready.profileId, clock())
                session = s
                set(EngineStatus(EngineState.CONNECTED))
                EngineResult.Success(s)
            }
            is EngineResult.Failure -> synchronized(lock) {
                // The backend's message is cleaned again, in case it quoted the configuration.
                val error = EngineError.of(result.error.code, result.error.message, ready.secretValues(), result.error.retryable)
                set(EngineStatus(EngineState.FAILED, error))
                EngineResult.Failure(error)
            }
        }
    }

    override suspend fun disconnect(): EngineResult<Unit> {
        val needsStop = synchronized(lock) {
            val s = _state.value.state
            if (s != EngineState.CONNECTED && s != EngineState.CONNECTING && s != EngineState.FAILED) {
                return EngineResult.Success(Unit)
            }
            set(EngineStatus(EngineState.DISCONNECTING))
            true
        }
        check(needsStop)
        val result = backend.stop()
        synchronized(lock) {
            session = null
            // A prepared profile stays usable, so connect can be called again.
            set(EngineStatus(if (profile != null) EngineState.PREPARED else EngineState.READY))
        }
        return result
    }

    override suspend fun healthCheck(): EngineResult<EngineHealth> {
        val now = clock()
        if (_state.value.state != EngineState.CONNECTED) {
            return EngineResult.Success(EngineHealth(HealthStatus.NOT_CONNECTED, "Not connected", now))
        }
        val handshake = backend.statistics()?.lastHandshakeAtMillis
            ?: return EngineResult.Success(EngineHealth(HealthStatus.UNKNOWN, "No handshake time reported", now))
        val age = now - handshake
        val status = if (age in 0..MAX_HEALTHY_HANDSHAKE_AGE_MILLIS) HealthStatus.HEALTHY else HealthStatus.STALE
        return EngineResult.Success(EngineHealth(status, "Last handshake ${age / 1000} s ago", now))
    }

    override fun collectStatistics(): EngineStatistics? =
        if (_state.value.state == EngineState.CONNECTED) backend.statistics() else null

    override suspend fun runDiagnostics(): List<EngineDiagnostic> {
        val now = clock()
        val p = profile
        fun diagnostic(method: DiagnosticMethod, result: DiagnosticResult, confidence: Confidence, detail: String, code: EngineErrorCode? = null) =
            EngineDiagnostic(
                timestampMillis = now, networkType = null as NetworkType?, endpoint = null, protocol = "WireGuard",
                transport = Transport.UDP, method = method, result = result, latencyMillis = null, errorCategory = code,
                confidence = confidence, engineVersion = backend.engineVersion, tunnelled = null, detail = detail,
            )
        val out = mutableListOf<EngineDiagnostic>()
        if (p == null) {
            out += diagnostic(DiagnosticMethod.CONFIG_VALIDATION, DiagnosticResult.NOT_RUN, Confidence.UNKNOWN, "No profile is prepared")
        } else {
            val errors = WireGuardValidator.errors(p)
            out += diagnostic(
                DiagnosticMethod.CONFIG_VALIDATION,
                if (errors.isEmpty()) DiagnosticResult.PASSED else DiagnosticResult.FAILED,
                Confidence.CONFIRMED,
                if (errors.isEmpty()) "Profile is well formed. This does not show that the server is reachable." else errors.joinToString("; ") { it.message },
                if (errors.isEmpty()) null else EngineErrorCode.INVALID_CONFIGURATION,
            )
        }
        val availability = backend.availability()
        if (availability is EngineAvailability.Unavailable) {
            out += diagnostic(
                DiagnosticMethod.HANDSHAKE_ATTEMPT, DiagnosticResult.NOT_RUN, Confidence.UNKNOWN,
                "Not run: ${availability.detail}", EngineErrorCode.BACKEND_UNAVAILABLE,
            )
        } else {
            val health = (healthCheck() as EngineResult.Success).value
            out += diagnostic(
                DiagnosticMethod.HANDSHAKE_RECENCY,
                when (health.status) {
                    HealthStatus.HEALTHY -> DiagnosticResult.PASSED
                    HealthStatus.STALE -> DiagnosticResult.FAILED
                    HealthStatus.NOT_CONNECTED -> DiagnosticResult.NOT_RUN
                    HealthStatus.UNKNOWN -> DiagnosticResult.INCONCLUSIVE
                },
                if (health.status == HealthStatus.UNKNOWN) Confidence.UNKNOWN else Confidence.BEST_EFFORT,
                health.detail,
            )
        }
        return out
    }

    override suspend fun release() {
        disconnect()
        synchronized(lock) {
            profile = null
            set(EngineStatus(EngineState.UNINITIALIZED))
        }
    }

    private companion object {
        // Sessions rekey about every 2 minutes; allow generous slack before calling a tunnel stale.
        const val MAX_HEALTHY_HANDSHAKE_AGE_MILLIS = 5 * 60 * 1000L
    }
}
