package org.netplatform.engines.wireguard


import org.netplatform.core.common.IpPrefix
import org.netplatform.core.engineapi.EngineConfiguration
import org.netplatform.core.engineapi.EngineId
import org.netplatform.core.security.Secret

val WIREGUARD_ENGINE_ID = EngineId("wireguard")

data class Endpoint(val host: String, val port: Int)

data class InterfaceConfig(
    val privateKey: Secret,
    val addresses: List<IpPrefix>,
    val dns: List<String>,
    val mtu: Int?,
    val listenPort: Int?,
)

data class PeerConfig(
    val publicKey: String,
    val presharedKey: Secret?,
    val endpoint: Endpoint?,
    val allowedIps: List<IpPrefix>,
    val persistentKeepaliveSeconds: Int?,
)

/**
 * A WireGuard profile. It shares nothing with other engines' configuration. Secrets are held
 * in [Secret], so printing a profile never reveals them.
 */
data class WireGuardProfile(
    override val profileId: String,
    val name: String,
    val iface: InterfaceConfig,
    val peers: List<PeerConfig>,
    override val schemaVersion: Int = SCHEMA_VERSION,
) : EngineConfiguration {
    override val engineId: EngineId get() = WIREGUARD_ENGINE_ID

    /** Raw secret values, for redacting text that might contain them. */
    fun secretValues(): List<String> =
        listOf(iface.privateKey.reveal()) + peers.mapNotNull { it.presharedKey?.reveal() }

    companion object {
        const val SCHEMA_VERSION = 1
    }
}

enum class IssueCode {
    TOO_LARGE, SYNTAX_ERROR, FORBIDDEN_DIRECTIVE, UNSUPPORTED_KEY, DUPLICATE_KEY, MISSING_SECTION,
    MISSING_FIELD, INVALID_VALUE, DUPLICATE_PEER, TOO_MANY_PEERS, TOO_MANY_PROFILES, STORAGE_FAILURE,
    WARN_FULL_TUNNEL, WARN_NO_KEEPALIVE, WARN_HOSTNAME_ENDPOINT, WARN_NO_DNS, WARN_NO_PRESHARED_KEY,
}

/** Never contains a secret value. [line] is 1-based, or null when not tied to a line. */
data class ConfigIssue(val code: IssueCode, val line: Int?, val field: String?, val message: String) {
    val isWarning: Boolean get() = code.name.startsWith("WARN_")
}
