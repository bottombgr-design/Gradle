package org.netplatform.core.monitoring

/** How sure the app attribution of a flow is. Never shown as a specific app when [UNKNOWN]. */
enum class Attribution {
    /** Android's connection-owner lookup returned the owning uid for this flow. */
    CONFIRMED,
    /** Some link in the chain is a guess (for example a uid shared by several packages). */
    BEST_EFFORT,
    /** The owner could not be found. */
    UNKNOWN,
}

enum class FlowResult {
    /** Packets were handed to an engine. This is not proof that the remote side answered. */
    FORWARDED,
    REFUSED_NO_ROUTE,
    REFUSED_ENGINE_FAILED,
    REFUSED_OWNER_UNKNOWN,
    /** Some packets were forwarded and some refused. */
    PARTIAL,
}

enum class RuleKind { APP, DESTINATION, NONE }

/**
 * Metadata about one connection. There is no payload and no source address in it, by design.
 * [bytesUp] and [bytesDown] count whole IP packets, headers included.
 */
data class FlowRecord(
    val protocol: Int,
    val destination: String,
    val destinationPort: Int,
    val uid: Int?,
    val attribution: Attribution,
    /** Only set when a plain DNS answer seen in this tunnel named the destination. */
    val hostname: String?,
    val startMillis: Long,
    val endMillis: Long,
    val bytesUp: Long,
    val bytesDown: Long,
    val packetsUp: Long,
    val packetsDown: Long,
    val engineId: String?,
    val rule: RuleKind,
    val result: FlowResult,
)

/** One plain DNS question seen in the tunnel. Encrypted DNS cannot be seen and is not claimed. */
data class DnsRecord(
    val timeMillis: Long,
    val uid: Int?,
    val attribution: Attribution,
    val name: String,
    val queryType: Int,
)

enum class MonitorLevel(val maxActiveFlows: Int, val parseDns: Boolean) {
    /** Everything the monitor does. */
    NORMAL(1024, true),
    /** Fewer flows are tracked and DNS is not read. Used when the device is short on battery or memory. */
    REDUCED(128, false),
}

data class RetentionPolicy(
    val maxAgeMillis: Long = DEFAULT_AGE,
    val maxFlowRecords: Int = DEFAULT_COUNT,
    val maxDnsRecords: Int = DEFAULT_COUNT,
) {
    init {
        require(maxAgeMillis in MIN_AGE..MAX_AGE) { "Retention must be between one hour and 90 days" }
        require(maxFlowRecords in MIN_COUNT..MAX_COUNT) { "Flow record limit out of range" }
        require(maxDnsRecords in MIN_COUNT..MAX_COUNT) { "DNS record limit out of range" }
    }

    companion object {
        const val MIN_AGE = 60L * 60 * 1000
        const val MAX_AGE = 90L * 24 * 60 * 60 * 1000
        const val DEFAULT_AGE = 7L * 24 * 60 * 60 * 1000
        const val MIN_COUNT = 100
        const val MAX_COUNT = 100_000
        const val DEFAULT_COUNT = 5_000
    }
}
