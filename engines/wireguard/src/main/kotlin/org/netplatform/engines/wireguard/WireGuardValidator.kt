package org.netplatform.engines.wireguard


import java.util.Base64
import org.netplatform.core.common.IpLiteral
import org.netplatform.core.common.IpPrefix

/** Value checks shared by the parser and the engine. */
object WireGuardValidator {
    const val MIN_MTU = 1280
    const val MAX_MTU = 1500
    const val MAX_PEERS = 32
    const val MAX_KEEPALIVE_SECONDS = 65_535

    private val keyShape = Regex("""[A-Za-z0-9+/]{43}=""")
    private val label = Regex("""[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?""")

    /** A canonical Base64 encoding of exactly 32 bytes. It does not check that a key pair matches. */
    fun isValidKey(text: String): Boolean {
        if (!keyShape.matches(text)) return false
        val bytes = try {
            Base64.getDecoder().decode(text)
        } catch (_: IllegalArgumentException) {
            return false
        }
        return bytes.size == 32 && Base64.getEncoder().encodeToString(bytes) == text
    }

    fun isValidHostname(text: String): Boolean {
        if (text.isEmpty() || text.length > 253) return false
        // Digits and dots only: it must be a valid IPv4 literal, not a malformed one.
        if (text.all { it.isDigit() || it == '.' }) return IpLiteral.isIpv4(text)
        return text.split('.').all { label.matches(it) }
    }

    /** Parses "host:port", "ipv4:port" or "[ipv6]:port". Returns null if invalid. */
    fun parseEndpoint(text: String): Endpoint? {
        val host: String
        val portText: String
        if (text.startsWith("[")) {
            val close = text.indexOf("]:")
            if (close < 0) return null
            host = text.substring(1, close)
            portText = text.substring(close + 2)
            if (!IpLiteral.isIpv6(host)) return null
        } else {
            val colon = text.lastIndexOf(':')
            if (colon < 0) return null
            host = text.substring(0, colon)
            portText = text.substring(colon + 1)
            if (!isValidHostname(host)) return null
        }
        if (portText.isEmpty() || portText.length > 5 || !portText.all { it.isDigit() }) return null
        val port = portText.toInt()
        return if (port in 1..65_535) Endpoint(host, port) else null
    }

    fun isValidMtu(mtu: Int) = mtu in MIN_MTU..MAX_MTU

    fun isDefaultRoute(prefix: IpPrefix) = prefix.prefixLength == 0

    /** Problems that make a profile unusable. Messages never contain secret values. */
    fun errors(profile: WireGuardProfile): List<ConfigIssue> = buildList {
        fun err(code: IssueCode, field: String, message: String) = add(ConfigIssue(code, null, field, message))
        if (profile.name.isBlank()) err(IssueCode.MISSING_FIELD, "Name", "Profile name is required")
        if (profile.iface.privateKey.reveal().let { !isValidKey(it) }) {
            err(IssueCode.INVALID_VALUE, "PrivateKey", "PrivateKey must be a Base64 encoded 32-byte key")
        }
        if (profile.iface.addresses.isEmpty()) err(IssueCode.MISSING_FIELD, "Address", "At least one Address is required")
        profile.iface.dns.filterNot { IpLiteral.isIp(it) }.forEach {
            err(IssueCode.INVALID_VALUE, "DNS", "DNS entries must be IP addresses")
        }
        profile.iface.mtu?.let {
            if (!isValidMtu(it)) err(IssueCode.INVALID_VALUE, "MTU", "MTU must be between $MIN_MTU and $MAX_MTU")
        }
        profile.iface.listenPort?.let {
            if (it !in 1..65_535) err(IssueCode.INVALID_VALUE, "ListenPort", "ListenPort must be between 1 and 65535")
        }
        if (profile.peers.isEmpty()) err(IssueCode.MISSING_SECTION, "Peer", "At least one Peer is required")
        if (profile.peers.size > MAX_PEERS) err(IssueCode.TOO_MANY_PEERS, "Peer", "At most $MAX_PEERS peers are supported")
        if (profile.peers.map { it.publicKey }.distinct().size != profile.peers.size) {
            err(IssueCode.DUPLICATE_PEER, "PublicKey", "Two peers share a PublicKey")
        }
        profile.peers.forEachIndexed { i, peer ->
            val where = "Peer ${i + 1}"
            if (!isValidKey(peer.publicKey)) err(IssueCode.INVALID_VALUE, "PublicKey", "$where: PublicKey must be a Base64 encoded 32-byte key")
            if (peer.presharedKey != null && !isValidKey(peer.presharedKey.reveal())) {
                err(IssueCode.INVALID_VALUE, "PresharedKey", "$where: PresharedKey must be a Base64 encoded 32-byte key")
            }
            if (peer.allowedIps.isEmpty()) err(IssueCode.MISSING_FIELD, "AllowedIPs", "$where: AllowedIPs is required")
            peer.endpoint?.let {
                if (parseEndpoint(if (':' in it.host) "[${it.host}]:${it.port}" else "${it.host}:${it.port}") == null) {
                    err(IssueCode.INVALID_VALUE, "Endpoint", "$where: Endpoint is invalid")
                }
            }
            peer.persistentKeepaliveSeconds?.let {
                if (it !in 0..MAX_KEEPALIVE_SECONDS) err(IssueCode.INVALID_VALUE, "PersistentKeepalive", "$where: PersistentKeepalive must be 0 to $MAX_KEEPALIVE_SECONDS")
            }
        }
    }

    /** Things worth telling the user that do not block use. */
    fun warnings(profile: WireGuardProfile): List<ConfigIssue> = buildList {
        fun warn(code: IssueCode, field: String, message: String) = add(ConfigIssue(code, null, field, message))
        if (profile.iface.dns.isEmpty()) {
            warn(IssueCode.WARN_NO_DNS, "DNS", "No DNS server is set, so name lookups may bypass the tunnel or fail")
        }
        profile.peers.forEachIndexed { i, peer ->
            val where = "Peer ${i + 1}"
            if (peer.allowedIps.any(::isDefaultRoute)) {
                warn(IssueCode.WARN_FULL_TUNNEL, "AllowedIPs", "$where: routes all traffic of its address family through the tunnel")
            }
            if (peer.endpoint != null && (peer.persistentKeepaliveSeconds ?: 0) == 0) {
                warn(IssueCode.WARN_NO_KEEPALIVE, "PersistentKeepalive", "$where: without keepalive, a peer behind NAT may stop receiving traffic")
            }
            if (peer.endpoint != null && !IpLiteral.isIp(peer.endpoint.host)) {
                warn(IssueCode.WARN_HOSTNAME_ENDPOINT, "Endpoint", "$where: the endpoint name is resolved by the platform, outside the tunnel")
            }
            if (peer.presharedKey == null) {
                warn(IssueCode.WARN_NO_PRESHARED_KEY, "PresharedKey", "$where: no PresharedKey, so there is no extra post-quantum protection layer")
            }
        }
    }
}
