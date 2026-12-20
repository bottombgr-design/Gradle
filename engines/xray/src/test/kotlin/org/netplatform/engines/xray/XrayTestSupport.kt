package org.netplatform.engines.xray

object XrayTestSupport {
    const val ID = "11111111-2222-3333-4444-555555555555"
    const val KEY = "B1b2B1b2B1b2B1b2B1b2B1b2B1b2B1b2B1b2B1b2B1b"

    fun profile(link: String = "vless://$ID@vpn.example.com:443?security=reality&sni=front.example.net&pbk=$KEY&sid=ab12&flow=xtls-rprx-vision"): XrayProfile =
        (XrayLinkParser.parse("p1", "Test", link) as XrayParseOutcome.Success).profile

    class FakeBridge : NativeXrayBridge {
        override var isLoaded = true
        var result: XrayStartResult = XrayStartResult.Started(5)
        var socketsToProtect = listOf(21, 22)
        var stats: String? = "to_engine_packets=3\nto_engine_bytes=300\nfrom_engine_packets=2\nfrom_engine_bytes=200\nto_engine_dropped=1\nfrom_engine_dropped=0\nsockets_refused=2\n"
        val started = mutableListOf<String>()
        val stopped = mutableListOf<Int>()
        var mtuSeen = 0
        var sentLengths = mutableListOf<Int>()

        override fun start(config: String, mtu: Int, callbacks: XrayCallbacks): XrayStartResult {
            started += config
            mtuSeen = mtu
            if (result is XrayStartResult.Started) {
                for (fd in socketsToProtect) if (!callbacks.protect(fd)) return XrayStartResult.Failed(NativeXrayBridge.ERR_INTERNAL, "a socket could not be protected")
            }
            return result
        }
        override fun stop(handle: Int) { stopped += handle }
        override fun send(handle: Int, packet: ByteArray, length: Int): Boolean { sentLengths += length; return true }
        override fun receive(handle: Int, buffer: ByteArray, timeoutMillis: Long) = 0
        override fun statistics(handle: Int) = stats
    }
}
