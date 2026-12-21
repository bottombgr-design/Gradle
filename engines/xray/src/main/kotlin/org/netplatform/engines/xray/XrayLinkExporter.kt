package org.netplatform.engines.xray

/**
 * Writes a profile as a `vless://` link that [XrayLinkParser] reads back to the same profile.
 * The link holds the user id, so it is a secret: it is used for encrypted storage, and an
 * export meant for people must leave the id out ([includeSecrets] = false).
 */
object XrayLinkExporter {
    private const val MASKED_ID = "00000000-0000-0000-0000-000000000000"

    fun export(profile: XrayProfile, includeSecrets: Boolean): String {
        val params = linkedMapOf<String, String>()
        if (profile.network != XrayNetwork.TCP) params["type"] = profile.network.wire
        if (profile.security != XraySecurity.NONE) params["security"] = profile.security.wire
        if (profile.flow != XrayFlow.NONE) params["flow"] = profile.flow.wire
        profile.tls?.let {
            params["sni"] = it.serverName
            params["fp"] = it.fingerprint
            if (it.alpn.isNotEmpty()) params["alpn"] = it.alpn.joinToString(",")
        }
        profile.reality?.let {
            params["sni"] = it.serverName
            params["fp"] = it.fingerprint
            params["pbk"] = it.publicKey
            params["sid"] = it.shortId
            params["spx"] = it.spiderX
        }
        profile.webSocket?.let {
            params["path"] = it.path
            it.hostHeader?.let { h -> params["host"] = h }
        }
        val host = profile.server.host.let { if (':' in it) "[$it]" else it }
        val id = if (includeSecrets) profile.userId.reveal() else MASKED_ID
        val query = params.entries.joinToString("&") { "${it.key}=${encode(it.value)}" }
        return buildString {
            append("vless://").append(id).append('@').append(host).append(':').append(profile.server.port)
            if (query.isNotEmpty()) append('?').append(query)
        }
    }

    private fun encode(value: String): String {
        val out = StringBuilder()
        for (b in value.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            if (c.toChar() in 'A'..'Z' || c.toChar() in 'a'..'z' || c.toChar() in '0'..'9' || c.toChar() in "-._~/") {
                out.append(c.toChar())
            } else {
                out.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
            }
        }
        return out.toString()
    }
}
