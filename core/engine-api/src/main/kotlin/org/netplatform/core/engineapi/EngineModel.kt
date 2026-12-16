package org.netplatform.core.engineapi


import org.netplatform.core.common.NetworkType
import org.netplatform.core.security.Redactor

@JvmInline
value class EngineId(val value: String) {
    init {
        require(value.isNotBlank() && value.all { it.isLowerCase() || it.isDigit() || it == '-' }) {
            "Engine id must be lower-case letters, digits or '-'"
        }
    }

    override fun toString(): String = value
}

/** How an engine attaches to the data path (spec 3.3). */
enum class AdapterType { IP_TUNNEL, TRANSPARENT_PROXY, NATIVE_ENGINE, EXTERNAL_INTEGRATION }

enum class Transport { UDP, TCP, QUIC }

data class EngineDescriptor(
    val id: EngineId,
    val displayName: String,
    val adapterType: AdapterType,
    /** Version of the embedded engine or library, or null while none is embedded. */
    val engineVersion: String?,
)

/** What an engine declares it can do. Nothing is inferred from another engine. */
data class EngineCapabilities(
    val adapterType: AdapterType,
    val tunnelsIpv4: Boolean,
    val tunnelsIpv6: Boolean,
    val transports: Set<Transport>,
    val supportsDnsConfiguration: Boolean,
    val mtuRange: IntRange?,
    val notes: List<String> = emptyList(),
)

enum class UnavailableReason { NATIVE_BACKEND_NOT_INTEGRATED, LICENSING_BLOCKED, NOT_IMPLEMENTED }

sealed interface EngineAvailability {
    data object Available : EngineAvailability
    data class Unavailable(val reason: UnavailableReason, val detail: String) : EngineAvailability
}

/** Implemented by each engine's own configuration type. */
interface EngineConfiguration {
    val engineId: EngineId
    val profileId: String
    val schemaVersion: Int
}

enum class EngineState {
    UNINITIALIZED, UNAVAILABLE, READY, PREPARED, CONNECTING, CONNECTED, DISCONNECTING, FAILED,
}

data class EngineStatus(val state: EngineState, val error: EngineError? = null) {
    init {
        require((state == EngineState.FAILED) == (error != null)) { "An error is required in FAILED and forbidden otherwise" }
    }
}

enum class EngineErrorCode {
    BACKEND_UNAVAILABLE,
    INVALID_CONFIGURATION,
    INVALID_STATE,
    AUTHENTICATION_FAILED,
    HANDSHAKE_TIMEOUT,
    DNS_FAILURE,
    NETWORK_UNREACHABLE,
    PERMISSION_DENIED,
    RESOURCE_LIMIT,
    INTERNAL,
}

/** The message is always redacted. Branch on [code], never on the text. */
class EngineError private constructor(val code: EngineErrorCode, val message: String, val retryable: Boolean) {
    override fun toString(): String = "EngineError($code: $message)"
    override fun equals(other: Any?) =
        other is EngineError && code == other.code && message == other.message && retryable == other.retryable
    override fun hashCode(): Int = 31 * code.hashCode() + message.hashCode()

    companion object {
        fun of(
            code: EngineErrorCode,
            message: String,
            knownSecrets: Collection<String> = emptyList(),
            retryable: Boolean = false,
        ) = EngineError(code, Redactor.redact(message, knownSecrets), retryable)
    }
}

sealed interface EngineResult<out T> {
    data class Success<T>(val value: T) : EngineResult<T>
    data class Failure(val error: EngineError) : EngineResult<Nothing>
}

data class EngineSession(
    val id: String,
    val engineId: EngineId,
    val profileId: String,
    val startedAtMillis: Long,
)

sealed interface EngineEvent {
    val atMillis: Long
    data class StateChanged(override val atMillis: Long, val status: EngineStatus) : EngineEvent
    data class Note(override val atMillis: Long, val message: String) : EngineEvent
}

/** A null value means "not measured", never zero. */
data class EngineStatistics(
    val receivedBytes: Long?,
    val sentBytes: Long?,
    val lastHandshakeAtMillis: Long?,
)

enum class HealthStatus { NOT_CONNECTED, UNKNOWN, HEALTHY, STALE }

/** Health describes recent protocol activity only. It is not evidence about the server operator. */
data class EngineHealth(val status: HealthStatus, val detail: String, val checkedAtMillis: Long)

enum class DiagnosticMethod { CONFIG_VALIDATION, HANDSHAKE_RECENCY, HANDSHAKE_ATTEMPT }
enum class DiagnosticResult { PASSED, FAILED, NOT_RUN, INCONCLUSIVE }
enum class Confidence { CONFIRMED, BEST_EFFORT, UNKNOWN }

/** One stored test result (spec 10). Results go stale; see the compatibility policy in Phase 07. */
data class EngineDiagnostic(
    val timestampMillis: Long,
    val networkType: NetworkType?,
    val endpoint: String?,
    val protocol: String,
    val transport: Transport?,
    val method: DiagnosticMethod,
    val result: DiagnosticResult,
    val latencyMillis: Long?,
    val errorCategory: EngineErrorCode?,
    val confidence: Confidence,
    val engineVersion: String?,
    /** True if the test ran through the tunnel, false if direct, null if not applicable. */
    val tunnelled: Boolean?,
    val detail: String,
)

/** Result of checking a configuration. [errors] is empty when it can be used. */
data class ValidationReport(val errors: List<String>, val warnings: List<String>) {
    val isValid: Boolean get() = errors.isEmpty()
}
