package org.netplatform.engines.xray

import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import org.netplatform.core.security.Secret

/**
 * Parses a `vless://` share link into an [XrayProfile]. The text is untrusted: it is checked
 * field by field against a fixed set of accepted values, nothing in it is executed or passed on
 * as it is, and no message quotes it. Anything not understood is refused, not guessed.
 */
object XrayLinkParser {
    const val MAX_LINK_CHARS = 4096
    private const val MAX_NAME_CHARS = 64

    private val uuid = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private val label = Regex("^[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?$")
    private val ipv4 = Regex("^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$")
    private val publicKey = Regex("^[A-Za-z0-9_-]{43}$")
    private val hex = Regex("^[0-9a-fA-F]*$")
    private val fingerprints = setOf(
        "chrome", "firefox", "safari", "ios", "android", "edge", "360", "qq", "random", "randomized",
    )
    private val alpns = setOf("h2", "http/1.1")
    private val known = setOf(
        "type", "security", "encryption", "flow", "sni", "fp", "pbk", "sid", "spx", "path", "host",
        "alpn", "headertype", "allowinsecure",
    )

    fun parse(profileId: String, defaultName: String, text: String): XrayParseOutcome {
        val issues = mutableListOf<XrayIssue>()
        fun fail(code: XrayIssueCode, field: String?, message: String) {
            issues += XrayIssue(code, field, message)
        }

        val link = text.trim()
        if (link.length > MAX_LINK_CHARS) {
            return XrayParseOutcome.Failure(listOf(XrayIssue(XrayIssueCode.TOO_LARGE, null, "The link is longer than $MAX_LINK_CHARS characters")))
        }
        if (link.any { it.code < 0x20 || it.code == 0x7F || it.isWhitespace() }) {
            return XrayParseOutcome.Failure(listOf(XrayIssue(XrayIssueCode.SYNTAX_ERROR, null, "The link contains spaces or control characters")))
        }
        if (!link.startsWith("vless://", ignoreCase = true)) {
            return XrayParseOutcome.Failure(listOf(XrayIssue(XrayIssueCode.UNSUPPORTED_SCHEME, null, "Only vless:// links are supported")))
        }

        var rest = link.substring("vless://".length)
        var name = defaultName
        rest.indexOf('#').let { i ->
            if (i >= 0) {
                val decoded = decode(rest.substring(i + 1))
                if (decoded == null) fail(XrayIssueCode.INVALID_VALUE, "name", "The name is not valid percent-encoded text")
                else if (decoded.isNotBlank()) name = decoded.filter { !it.isISOControl() }.trim().take(MAX_NAME_CHARS)
                rest = rest.substring(0, i)
            }
        }
        val queryText = rest.indexOf('?').let { i -> if (i >= 0) rest.substring(i + 1).also { rest = rest.substring(0, i) } else "" }
        rest = rest.trimEnd('/')

        val at = rest.indexOf('@')
        if (at <= 0) {
            fail(XrayIssueCode.MISSING_FIELD, "id", "The link has no user id before the @")
            return XrayParseOutcome.Failure(issues)
        }
        val id = rest.substring(0, at)
        if (!uuid.matches(id)) fail(XrayIssueCode.INVALID_VALUE, "id", "The user id must be a UUID")

        val server = parseHostPort(rest.substring(at + 1), ::fail)

        val params = linkedMapOf<String, String>()
        if (queryText.isNotEmpty()) {
            for (pair in queryText.split('&')) {
                if (pair.isEmpty()) continue
                val eq = pair.indexOf('=')
                val key = (if (eq >= 0) pair.substring(0, eq) else pair).lowercase()
                val value = decode(if (eq >= 0) pair.substring(eq + 1) else "")
                if (value == null) {
                    fail(XrayIssueCode.INVALID_VALUE, key.take(20), "A parameter is not valid percent-encoded text")
                    continue
                }
                if (key in params) fail(XrayIssueCode.DUPLICATE_PARAMETER, key.take(20), "A parameter appears more than once")
                params[key] = value
                if (key !in known) {
                    issues += XrayIssue(XrayIssueCode.WARN_UNKNOWN_PARAMETER, key.take(20), "A parameter is not used and was ignored")
                }
            }
        }

        if ((params["encryption"] ?: "none") != "none") fail(XrayIssueCode.UNSUPPORTED_VALUE, "encryption", "Only encryption=none is supported")
        if ((params["headertype"] ?: "none") != "none") fail(XrayIssueCode.UNSUPPORTED_VALUE, "headerType", "Only headerType=none is supported")
        params["allowinsecure"]?.let {
            if (it != "0" && !it.equals("false", true) && it.isNotEmpty()) {
                fail(XrayIssueCode.UNSUPPORTED_VALUE, "allowInsecure", "Turning off certificate checks is not supported")
            }
        }

        val network = when (params["type"] ?: "tcp") {
            "tcp" -> XrayNetwork.TCP
            "ws" -> XrayNetwork.WEBSOCKET
            else -> { fail(XrayIssueCode.UNSUPPORTED_VALUE, "type", "Only type=tcp and type=ws are supported"); XrayNetwork.TCP }
        }
        val security = when (params["security"] ?: "none") {
            "none", "" -> XraySecurity.NONE
            "tls" -> XraySecurity.TLS
            "reality" -> XraySecurity.REALITY
            else -> { fail(XrayIssueCode.UNSUPPORTED_VALUE, "security", "Only security=none, tls and reality are supported"); XraySecurity.NONE }
        }
        val flow = when (params["flow"] ?: "") {
            "" -> XrayFlow.NONE
            "xtls-rprx-vision" -> XrayFlow.XTLS_RPRX_VISION
            else -> { fail(XrayIssueCode.UNSUPPORTED_VALUE, "flow", "Only flow=xtls-rprx-vision is supported"); XrayFlow.NONE }
        }
        if (flow == XrayFlow.XTLS_RPRX_VISION && (network != XrayNetwork.TCP || security == XraySecurity.NONE)) {
            fail(XrayIssueCode.INVALID_VALUE, "flow", "xtls-rprx-vision needs type=tcp with security=tls or reality")
        }

        val hostIsName = server != null && !isIp(server.host)
        val fingerprint = (params["fp"] ?: "chrome").also {
            if (it !in fingerprints) fail(XrayIssueCode.UNSUPPORTED_VALUE, "fp", "The fingerprint is not one of the supported names")
        }
        var tls: XrayTls? = null
        var reality: XrayReality? = null
        when (security) {
            XraySecurity.TLS -> {
                val sni = params["sni"]?.takeIf { it.isNotEmpty() } ?: if (hostIsName) server?.host else null
                if (sni == null) fail(XrayIssueCode.MISSING_FIELD, "sni", "A server name (sni) is required when the host is an IP address")
                else if (!isHostname(sni)) fail(XrayIssueCode.INVALID_VALUE, "sni", "The server name is not a valid host name")
                val list = params["alpn"]?.split(',')?.filter { it.isNotEmpty() } ?: emptyList()
                if (list.any { it !in alpns }) fail(XrayIssueCode.UNSUPPORTED_VALUE, "alpn", "Only h2 and http/1.1 are supported")
                if (sni != null) tls = XrayTls(sni, fingerprint, list)
            }
            XraySecurity.REALITY -> {
                val sni = params["sni"]
                if (sni.isNullOrEmpty()) fail(XrayIssueCode.MISSING_FIELD, "sni", "A server name (sni) is required for reality")
                else if (!isHostname(sni)) fail(XrayIssueCode.INVALID_VALUE, "sni", "The server name is not a valid host name")
                val pbk = params["pbk"]
                if (pbk.isNullOrEmpty()) fail(XrayIssueCode.MISSING_FIELD, "pbk", "The server public key (pbk) is required for reality")
                else if (!publicKey.matches(pbk)) fail(XrayIssueCode.INVALID_VALUE, "pbk", "The public key must be 43 base64url characters")
                val sid = params["sid"] ?: ""
                if (sid.length > 16 || sid.length % 2 != 0 || !hex.matches(sid)) {
                    fail(XrayIssueCode.INVALID_VALUE, "sid", "The short id must be 0 to 16 hex digits, an even number of them")
                }
                val spx = params["spx"]?.takeIf { it.isNotEmpty() } ?: "/"
                if (!spx.startsWith("/") || spx.length > 128) fail(XrayIssueCode.INVALID_VALUE, "spx", "The spider path must start with / and be at most 128 characters")
                if (sni != null && pbk != null && issues.none { !it.isWarning }) {
                    reality = XrayReality(sni, fingerprint, pbk, sid.lowercase(), spx)
                }
            }
            XraySecurity.NONE -> issues += XrayIssue(
                XrayIssueCode.WARN_NO_TRANSPORT_SECURITY, "security",
                "Without tls or reality, traffic to the server is not encrypted by the transport",
            )
        }

        var ws: XrayWebSocket? = null
        if (network == XrayNetwork.WEBSOCKET) {
            val path = params["path"]?.takeIf { it.isNotEmpty() } ?: "/"
            if (!path.startsWith("/") || path.length > 256) fail(XrayIssueCode.INVALID_VALUE, "path", "The path must start with / and be at most 256 characters")
            val host = params["host"]?.takeIf { it.isNotEmpty() }
            if (host != null && !isHostname(host) && !isIp(host)) fail(XrayIssueCode.INVALID_VALUE, "host", "The host header is not a valid host name")
            ws = XrayWebSocket(path, host)
        }

        if (issues.any { !it.isWarning } || server == null) {
            return XrayParseOutcome.Failure(issues.filter { !it.isWarning })
        }
        val profile = XrayProfile(
            profileId = profileId, name = name, server = server, userId = Secret(id.lowercase()),
            flow = flow, network = network, security = security, tls = tls, reality = reality, webSocket = ws,
        )
        return XrayParseOutcome.Success(profile, issues.filter { it.isWarning })
    }

    private fun parseHostPort(text: String, fail: (XrayIssueCode, String?, String) -> Unit): XrayServer? {
        val host: String
        val portText: String
        if (text.startsWith("[")) {
            val close = text.indexOf(']')
            if (close < 0) { fail(XrayIssueCode.INVALID_VALUE, "host", "The IPv6 address is missing its closing bracket"); return null }
            host = text.substring(1, close)
            val after = text.substring(close + 1)
            if (!after.startsWith(":")) { fail(XrayIssueCode.MISSING_FIELD, "port", "The link has no port"); return null }
            portText = after.substring(1)
            if (!isIpv6(host)) { fail(XrayIssueCode.INVALID_VALUE, "host", "The IPv6 address is not valid"); return null }
        } else {
            val colon = text.lastIndexOf(':')
            if (colon < 0) { fail(XrayIssueCode.MISSING_FIELD, "port", "The link has no port"); return null }
            host = text.substring(0, colon)
            portText = text.substring(colon + 1)
            if (!isHostname(host) && !ipv4.matches(host)) { fail(XrayIssueCode.INVALID_VALUE, "host", "The host is not a valid host name or IPv4 address"); return null }
        }
        val port = portText.toIntOrNull()
        if (port == null || port !in 1..65535 || portText.any { !it.isDigit() }) {
            fail(XrayIssueCode.INVALID_VALUE, "port", "The port must be a number from 1 to 65535")
            return null
        }
        return XrayServer(host.lowercase(), port)
    }

    internal fun isHostname(value: String): Boolean {
        if (value.isEmpty() || value.length > 253 || ipv4.matches(value)) return false
        return value.trimEnd('.').split('.').all { label.matches(it) }
    }

    internal fun isIp(value: String) = ipv4.matches(value) || isIpv6(value)

    private fun isIpv6(value: String): Boolean {
        if (!value.contains(':') || value.any { !(it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.') }) return false
        // The text holds only hex digits, colons and dots, so this parses a literal and never does a lookup.
        return try { InetAddress.getByName(value) is java.net.Inet6Address } catch (_: Exception) { false }
    }

    /** Percent-decoding as UTF-8; null for a bad sequence. A '+' stays a '+'. */
    private fun decode(text: String): String? {
        if (!text.contains('%')) return text
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '%') {
                if (i + 3 > text.length) return null
                val v = text.substring(i + 1, i + 3).toIntOrNull(16) ?: return null
                out.write(v)
                i += 3
            } else {
                out.write(c.toString().toByteArray(Charsets.UTF_8))
                i++
            }
        }
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(out.toByteArray())).toString()
        } catch (_: CharacterCodingException) { null }
    }
}
