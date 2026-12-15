package org.netplatform.engines.wireguard


import org.netplatform.core.security.Redactor

object WireGuardConfigExporter {
    /**
     * With [includeSecrets] false, secrets are masked. That text is for display and
     * diagnostics and cannot be imported again. Include secrets only for an explicit user export.
     */
    fun export(profile: WireGuardProfile, includeSecrets: Boolean): String = buildString {
        fun secret(value: String) = if (includeSecrets) value else Redactor.MASK
        appendLine("[Interface]")
        appendLine("PrivateKey = ${secret(profile.iface.privateKey.reveal())}")
        appendLine("Address = ${profile.iface.addresses.joinToString(", ") { "${it.address}/${it.prefixLength}" }}")
        if (profile.iface.dns.isNotEmpty()) appendLine("DNS = ${profile.iface.dns.joinToString(", ")}")
        profile.iface.mtu?.let { appendLine("MTU = $it") }
        profile.iface.listenPort?.let { appendLine("ListenPort = $it") }
        profile.peers.forEach { peer ->
            appendLine()
            appendLine("[Peer]")
            appendLine("PublicKey = ${peer.publicKey}")
            peer.presharedKey?.let { appendLine("PresharedKey = ${secret(it.reveal())}") }
            peer.endpoint?.let {
                appendLine("Endpoint = ${if (':' in it.host) "[${it.host}]" else it.host}:${it.port}")
            }
            appendLine("AllowedIPs = ${peer.allowedIps.joinToString(", ") { "${it.address}/${it.prefixLength}" }}")
            peer.persistentKeepaliveSeconds?.let { appendLine("PersistentKeepalive = $it") }
        }
    }
}
