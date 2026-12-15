package org.netplatform.engines.wireguard


import java.util.Base64

/**
 * Translates a profile into the text that wireguard-go's configuration interface accepts, and
 * reads its statistics back. The text contains private keys: keep it out of logs and clear
 * references to it as soon as it has been handed to the native side.
 * The key names follow the cross-platform WireGuard configuration protocol and must be
 * checked against the pinned wireguard-go version when the native side is built.
 */
object WireGuardUapi {
    /** [resolvedEndpoints] maps a peer index to a literal "ip:port" or "[ipv6]:port". */
    fun build(profile: WireGuardProfile, resolvedEndpoints: Map<Int, String>): String = buildString {
        appendLine("private_key=${hex(profile.iface.privateKey.reveal())}")
        profile.iface.listenPort?.let { appendLine("listen_port=$it") }
        appendLine("replace_peers=true")
        profile.peers.forEachIndexed { index, peer ->
            appendLine("public_key=${hex(peer.publicKey)}")
            peer.presharedKey?.let { appendLine("preshared_key=${hex(it.reveal())}") }
            resolvedEndpoints[index]?.let { appendLine("endpoint=$it") }
            peer.persistentKeepaliveSeconds?.let { appendLine("persistent_keepalive_interval=$it") }
            appendLine("replace_allowed_ips=true")
            peer.allowedIps.forEach { appendLine("allowed_ip=${it.address}/${it.prefixLength}") }
        }
    }

    /** Hex strings of every secret in [profile], for redacting error text. */
    fun secretHex(profile: WireGuardProfile): List<String> =
        profile.secretValues().map(::hex)

    fun hex(base64Key: String): String =
        Base64.getDecoder().decode(base64Key).joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    /** Sums traffic over all peers. The handshake time is the newest one, or null if none happened. */
    fun parseStatistics(text: String, nowMillis: Long): WireGuardStats {
        var rx = 0L
        var tx = 0L
        var handshake: Long? = null
        var seconds = 0L
        text.lineSequence().forEach { line ->
            val key = line.substringBefore('=', "")
            val value = line.substringAfter('=', "").trim().toLongOrNull() ?: return@forEach
            when (key) {
                "rx_bytes" -> rx += value
                "tx_bytes" -> tx += value
                "last_handshake_time_sec" -> seconds = value
                "last_handshake_time_nsec" -> {
                    if (seconds > 0) {
                        val at = seconds * 1000 + value / 1_000_000
                        // A time in the future cannot be right; ignore it rather than trust it.
                        if (at <= nowMillis + CLOCK_SLACK_MILLIS && (handshake == null || at > handshake!!)) handshake = at
                    }
                    seconds = 0
                }
            }
        }
        return WireGuardStats(rx, tx, handshake)
    }

    private const val CLOCK_SLACK_MILLIS = 60_000L
}

data class WireGuardStats(val receivedBytes: Long, val sentBytes: Long, val lastHandshakeAtMillis: Long?)
