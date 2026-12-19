package org.netplatform.engines.xray

/**
 * Builds the JSON the native Xray engine runs, from an [XrayProfile] and nothing else. No text
 * that came from an import is ever copied into the output: every value passes through the typed
 * model first, and every string is escaped here. The native side checks the result again.
 */
object XrayConfigBuilder {
    const val MIN_MTU = 1280
    const val MAX_MTU = 1500

    /**
     * @param serverAddress what to connect to. Pass the address resolved on the underlying
     *   network (as the WireGuard engine does) so the server name is not looked up by the engine;
     *   the TLS server name still comes from the profile.
     */
    fun build(profile: XrayProfile, mtu: Int, serverAddress: String = profile.server.host): String {
        require(mtu in MIN_MTU..MAX_MTU) { "The MTU must be between $MIN_MTU and $MAX_MTU" }
        require(XrayLinkParser.isHostname(serverAddress) || XrayLinkParser.isIp(serverAddress)) {
            "The server address must be a host name or an IP address"
        }
        val stream = streamSettings(profile)
        val flow = if (profile.flow == XrayFlow.NONE) "" else ",\"flow\":${q(profile.flow.wire)}"
        return buildString {
            append("""{"inbounds":[{"tag":"tun-in","protocol":"tun","settings":{"name":"np0","MTU":$mtu}}],""")
            append(""""outbounds":[{"tag":"proxy","protocol":"vless","settings":{"vnext":[{""")
            append(""""address":${q(serverAddress)},"port":${profile.server.port},"users":[{""")
            append(""""id":${q(profile.userId.reveal())},"encryption":"none"$flow}]}]},""")
            append(""""streamSettings":$stream}]}""")
        }
    }

    private fun streamSettings(p: XrayProfile): String = buildString {
        append("""{"network":${q(p.network.wire)},"security":${q(p.security.wire)}""")
        p.tls?.let {
            append(""","tlsSettings":{"serverName":${q(it.serverName)},"fingerprint":${q(it.fingerprint)}""")
            if (it.alpn.isNotEmpty()) append(""","alpn":[${it.alpn.joinToString(",") { a -> q(a) }}]""")
            append("}")
        }
        p.reality?.let {
            append(""","realitySettings":{"serverName":${q(it.serverName)},"fingerprint":${q(it.fingerprint)},""")
            append(""""publicKey":${q(it.publicKey)},"shortId":${q(it.shortId)},"spiderX":${q(it.spiderX)}}""")
        }
        p.webSocket?.let {
            append(""","wsSettings":{"path":${q(it.path)}""")
            if (it.hostHeader != null) append(""","headers":{"Host":${q(it.hostHeader)}}""")
            append("}")
        }
        append("}")
    }

    /** A JSON string literal. Everything outside printable ASCII is escaped. */
    internal fun q(value: String): String = buildString {
        append('"')
        for (c in value) {
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                c == '\t' -> append("\\t")
                c.code < 0x20 || c.code > 0x7E -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        append('"')
    }
}
