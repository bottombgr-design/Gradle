package org.netplatform.engines.xray

/**
 * Static checks of a stored profile. The parser already refuses bad links, but profiles also
 * come back from storage, so the engine checks again instead of trusting what it reads.
 */
object XrayValidator {
    class Problem(val message: String)

    private val uuid = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    private val shortId = Regex("^([0-9a-f]{2}){0,8}$")

    fun errors(p: XrayProfile): List<Problem> = buildList {
        fun bad(message: String) = add(Problem(message))
        if (p.profileId.isBlank()) bad("The profile has no id")
        if (!XrayLinkParser.isHostname(p.server.host) && !XrayLinkParser.isIp(p.server.host)) bad("The server host is not valid")
        if (p.server.port !in 1..65535) bad("The server port must be from 1 to 65535")
        if (!uuid.matches(p.userId.reveal())) bad("The user id is not a UUID")
        when (p.security) {
            XraySecurity.TLS -> {
                if (p.tls == null) bad("TLS is selected but its settings are missing")
                if (p.reality != null) bad("REALITY settings are present with TLS selected")
            }
            XraySecurity.REALITY -> {
                if (p.reality == null) bad("REALITY is selected but its settings are missing")
                if (p.tls != null) bad("TLS settings are present with REALITY selected")
            }
            XraySecurity.NONE -> if (p.tls != null || p.reality != null) bad("Security settings are present with none selected")
        }
        p.reality?.let {
            if (it.publicKey.length != 43) bad("The REALITY public key is not valid")
            if (!shortId.matches(it.shortId)) bad("The REALITY short id is not valid")
            if (!XrayLinkParser.isHostname(it.serverName)) bad("The REALITY server name is not valid")
        }
        p.tls?.let { if (!XrayLinkParser.isHostname(it.serverName)) bad("The TLS server name is not valid") }
        if (p.network == XrayNetwork.WEBSOCKET && p.webSocket == null) bad("WebSocket is selected but its settings are missing")
        if (p.network == XrayNetwork.TCP && p.webSocket != null) bad("WebSocket settings are present with TCP selected")
        if (p.flow == XrayFlow.XTLS_RPRX_VISION && (p.network != XrayNetwork.TCP || p.security == XraySecurity.NONE)) {
            bad("The vision flow needs TCP with TLS or REALITY")
        }
    }

    fun warnings(p: XrayProfile): List<Problem> = buildList {
        if (p.security == XraySecurity.NONE) {
            add(Problem("Without TLS or REALITY, traffic to the server is not encrypted by the transport"))
        }
    }
}
