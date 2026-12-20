package org.netplatform.engines.xray

import org.netplatform.core.engineapi.EngineConfiguration
import org.netplatform.core.engineapi.EngineId
import org.netplatform.core.security.Secret

val XRAY_ENGINE_ID = EngineId("xray")

data class XrayServer(val host: String, val port: Int)

enum class XrayNetwork(val wire: String) { TCP("tcp"), WEBSOCKET("ws") }

enum class XraySecurity(val wire: String) { NONE("none"), TLS("tls"), REALITY("reality") }

enum class XrayFlow(val wire: String) { NONE(""), XTLS_RPRX_VISION("xtls-rprx-vision") }

/** TLS to the server. Certificate verification is always on; there is no way to switch it off. */
data class XrayTls(val serverName: String, val fingerprint: String, val alpn: List<String>)

data class XrayReality(
    val serverName: String,
    val fingerprint: String,
    /** The server's public key. Public, but it identifies the server, so it is not logged. */
    val publicKey: String,
    val shortId: String,
    val spiderX: String,
)

data class XrayWebSocket(val path: String, val hostHeader: String?)

/**
 * A VLESS profile for the Xray engine. It shares nothing with other engines' configuration.
 * The user id is a credential and is held in [Secret], so printing a profile never reveals it.
 */
data class XrayProfile(
    override val profileId: String,
    val name: String,
    val server: XrayServer,
    val userId: Secret,
    val flow: XrayFlow,
    val network: XrayNetwork,
    val security: XraySecurity,
    val tls: XrayTls?,
    val reality: XrayReality?,
    val webSocket: XrayWebSocket?,
    override val schemaVersion: Int = SCHEMA_VERSION,
) : EngineConfiguration {
    override val engineId: EngineId get() = XRAY_ENGINE_ID

    /** Raw secret values, for redacting text that might contain them. */
    fun secretValues(): List<String> = listOf(userId.reveal())

    companion object {
        const val SCHEMA_VERSION = 1
    }
}

enum class XrayIssueCode {
    TOO_LARGE, SYNTAX_ERROR, UNSUPPORTED_SCHEME, UNSUPPORTED_VALUE, MISSING_FIELD, INVALID_VALUE,
    DUPLICATE_PARAMETER, TOO_MANY_PROFILES, STORAGE_FAILURE, WARN_NO_TRANSPORT_SECURITY, WARN_UNKNOWN_PARAMETER,
}

/** Never contains a value from the imported text, only the name of the field and the rule. */
data class XrayIssue(val code: XrayIssueCode, val field: String?, val message: String) {
    val isWarning: Boolean get() = code.name.startsWith("WARN_")
}

sealed interface XrayParseOutcome {
    data class Success(val profile: XrayProfile, val warnings: List<XrayIssue>) : XrayParseOutcome
    data class Failure(val issues: List<XrayIssue>) : XrayParseOutcome
}
