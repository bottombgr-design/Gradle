package org.netplatform.engines.wireguard


internal object TestProfiles {
    const val PRIVATE = "yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk="
    const val PEER = "xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg="
    const val PEER_2 = "gN65BkIKy1eCE9pP1wdc8ROUtkHLF2PfAqYdyYBz6EA="

    fun config(
        iface: String = "PrivateKey = $PRIVATE\nAddress = 10.0.0.2/32, fd00::2/128\nDNS = 10.0.0.1\nMTU = 1420",
        peer: String = "PublicKey = $PEER\nEndpoint = 203.0.113.5:51820\nAllowedIPs = 10.0.0.0/24\nPersistentKeepalive = 25",
    ) = "[Interface]\n$iface\n\n[Peer]\n$peer\n"

    fun profile(text: String = config()): WireGuardProfile =
        (WireGuardConfigParser.parse("p1", "Test", text) as ParseOutcome.Success).profile
}
