package org.netplatform.engines.xray

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XrayConfigBuilderTest {
    private val id = "11111111-2222-3333-4444-555555555555"
    private val pbk = "B".repeat(43)

    private fun profile(link: String) =
        (XrayLinkParser.parse("p", "n", link) as XrayParseOutcome.Success).profile

    @Suppress("UNCHECKED_CAST")
    private fun Map<String, Any?>.m(k: String) = this[k] as Map<String, Any?>

    @Suppress("UNCHECKED_CAST")
    private fun Map<String, Any?>.l(k: String) = this[k] as List<Map<String, Any?>>

    private fun built(link: String, mtu: Int = 1400, address: String? = null): Map<String, Any?> {
        val p = profile(link)
        return MiniJson.obj(if (address == null) XrayConfigBuilder.build(p, mtu) else XrayConfigBuilder.build(p, mtu, address))
    }

    @Test
    fun realityConfigurationHasExactlyTheExpectedShape() {
        val c = built("vless://$id@example.org:443?security=reality&sni=front.example.net&fp=firefox&pbk=$pbk&sid=ab&flow=xtls-rprx-vision")
        assertEquals(setOf("inbounds", "outbounds"), c.keys)
        val inbound = c.l("inbounds").single()
        assertEquals("tun", inbound["protocol"])
        assertEquals(1400L, inbound.m("settings")["MTU"])
        val out = c.l("outbounds").single()
        assertEquals("vless", out["protocol"])
        val server = out.m("settings").l("vnext").single()
        assertEquals("example.org", server["address"])
        assertEquals(443L, server["port"])
        val user = server.l("users").single()
        assertEquals(id, user["id"])
        assertEquals("none", user["encryption"])
        assertEquals("xtls-rprx-vision", user["flow"])
        val stream = out.m("streamSettings")
        assertEquals("tcp", stream["network"])
        assertEquals("reality", stream["security"])
        val r = stream.m("realitySettings")
        assertEquals("front.example.net", r["serverName"])
        assertEquals("firefox", r["fingerprint"])
        assertEquals(pbk, r["publicKey"])
        assertEquals("ab", r["shortId"])
        assertEquals("/", r["spiderX"])
    }

    @Test
    fun tlsWebSocketConfiguration() {
        val c = built("vless://$id@example.org:443?type=ws&security=tls&path=%2Fa%22b&host=cdn.example.net&alpn=h2")
        val out = c.l("outbounds").single()
        val user = out.m("settings").l("vnext").single().l("users").single()
        assertFalse("no flow unless asked for", user.containsKey("flow"))
        val stream = out.m("streamSettings")
        assertEquals("ws", stream["network"])
        val tls = stream.m("tlsSettings")
        assertEquals("example.org", tls["serverName"])
        assertEquals(listOf("h2"), tls["alpn"])
        val ws = stream.m("wsSettings")
        assertEquals("/a\"b", ws["path"])
        assertEquals("cdn.example.net", ws.m("headers")["Host"])
    }

    @Test
    fun certificateVerificationCanNeverBeSwitchedOff() {
        for (link in listOf(
            "vless://$id@example.org:443?security=tls",
            "vless://$id@example.org:443?security=reality&sni=a.example.net&pbk=$pbk",
        )) {
            val json = XrayConfigBuilder.build(profile(link), 1400)
            assertFalse(json.contains("allowInsecure", ignoreCase = true))
            assertFalse(json.contains("certificateFile") || json.contains("keyFile"))
        }
    }

    @Test
    fun theServerAddressCanBeReplacedByAResolvedOneAndTheServerNameStays() {
        val c = built("vless://$id@example.org:443?security=tls", address = "203.0.113.9")
        val out = c.l("outbounds").single()
        assertEquals("203.0.113.9", out.m("settings").l("vnext").single()["address"])
        assertEquals("example.org", out.m("streamSettings").m("tlsSettings")["serverName"])
        assertEquals("2001:db8::7", XrayConfigBuilder.build(profile("vless://$id@example.org:443"), 1400, "2001:db8::7").let {
            MiniJson.obj(it).l("outbounds").single().m("settings").l("vnext").single()["address"]
        })
    }

    @Test
    fun refusesAnUnusableMtuOrAddress() {
        val p = profile("vless://$id@example.org:443")
        for (mtu in listOf(0, 1279, 1501, 9000)) {
            assertTrue(runCatching { XrayConfigBuilder.build(p, mtu) }.isFailure)
        }
        for (address in listOf("", "bad host", "a\"b", "x".repeat(300))) {
            assertTrue("address '$address'", runCatching { XrayConfigBuilder.build(p, 1400, address) }.isFailure)
        }
    }

    @Test
    fun stringsAreEscapedSoNothingCanBreakOutOfAValue() {
        assertEquals("\"a\\\"b\\\\c\\n\\u0000\\u00e9\"", XrayConfigBuilder.q("a\"b\\c\n\u0000é"))
        val p = profile("vless://$id@example.org:443?type=ws&security=tls&path=%2F%22%2C%22x%22%3A%22y")
        val c = MiniJson.obj(XrayConfigBuilder.build(p, 1400))
        val ws = c.l("outbounds").single().m("streamSettings").m("wsSettings")
        assertEquals("/\",\"x\":\"y", ws["path"])
        assertNull(ws["x"])
    }
}
