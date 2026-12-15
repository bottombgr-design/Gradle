package org.netplatform.core.engineapi


/** Keepalive facts for one protocol. Absent controls are declared, never assumed. */
data class KeepalivePower(
    val supported: Boolean,
    val protocolMinSeconds: Int?,
    val protocolMaxSeconds: Int?,
    /** The user may set it in the profile. */
    val userConfigurable: Boolean,
    /** Whether the app may change it by itself. Must stay false unless NAT behaviour was evaluated. */
    val automaticAdjustmentAllowed: Boolean,
)

/**
 * Power-related controls an engine supports (spec 17.2). A profile can only describe workload
 * such as probing; it has no field that could weaken encryption, routing or the kill switch.
 */
data class ProtocolPowerProfile(
    val engineId: EngineId,
    val keepalive: KeepalivePower,
    val minHealthCheckIntervalSeconds: Int,
    val supportsDeferredDiagnostics: Boolean,
    val notes: List<String> = emptyList(),
) {
    fun violations(): List<String> = buildList {
        if (keepalive.supported) {
            val lo = keepalive.protocolMinSeconds
            val hi = keepalive.protocolMaxSeconds
            if (lo == null || hi == null || lo > hi) add("Keepalive range is missing or inverted")
        } else if (keepalive.userConfigurable || keepalive.automaticAdjustmentAllowed) {
            add("Keepalive is unsupported but marked adjustable")
        }
        if (minHealthCheckIntervalSeconds < MIN_HEALTH_CHECK_SECONDS) {
            add("Health checks more often than every $MIN_HEALTH_CHECK_SECONDS seconds are not allowed")
        }
        if (keepalive.automaticAdjustmentAllowed) add("Automatic keepalive changes are not allowed")
    }

    companion object {
        const val MIN_HEALTH_CHECK_SECONDS = 15
    }
}
