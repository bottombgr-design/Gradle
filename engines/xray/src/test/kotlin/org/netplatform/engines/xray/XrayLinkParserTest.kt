package org.netplatform.engines.xray

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XrayLinkParserTest {
    private val id = "11111111-2222-3333-4444-555555555555"
    private val pbk = "A".repeat(43)

    private fun ok(link: String) = XrayLinkParser.parse("p", "Default", link) as XrayParseOutcome.Success
    private fun bad(link: String) = (XrayLinkParser.parse("p", "Default", link) as XrayParseOutcome.Failure).issues

    private val reality = "vless://$id@example.org:443?type=tcp&security=reality&sni=front.example.net" +
        "&fp=chrome&pbk=$pbk&sid=ab12&flow=xtls-rprx-vision&spx=%2Fx#My%20server"

    @Test
    fun parsesARealityLink() {
        val p = ok(reality).profile
        assertEquals("My server", p.name)
        assertEquals(XrayServer("example.org", 443), p.server)
        assertEquals(XraySecurity.REALITY, p.security)
        assertEquals(XrayFlow.XTLS_RPRX_VISION, p.flow)
        assertEquals(XrayReality("front.example.net", "chrome", pbk, "ab12", "/x"), p.reality)
        assertEquals(id, p.userId.reveal())
        assertEquals("xray", p.engineId.value)
        assertNull(p.tls)
    }

    @Test
    fun parsesATlsWebSocketLinkWithDefaults() {
        val p = ok("vless://$id@Example.ORG:8443?type=ws&security=tls&path=%2Fws%3Fed%3D1&host=cdn.example.net&alpn=h2,http%2F1.1").profile
        assertEquals("example.org", p.server.host)
        assertEquals(XrayNetwork.WEBSOCKET, p.network)
        assertEquals(XrayTls("example.org", "chrome", listOf("h2", "http/1.1")), p.tls)
        assertEquals(XrayWebSocket("/ws?ed=1", "cdn.example.net"), p.webSocket)
        assertEquals("Default", p.name)
    }

    @Test
    fun acceptsIpv4AndIpv6HostsButTlsNeedsAServerNameForThem() {
        assertEquals("203.0.113.9", ok("vless://$id@203.0.113.9:443").profile.server.host)
        assertEquals("2001:db8::1", ok("vless://$id@[2001:db8::1]:443").profile.server.host)
        assertTrue(bad("vless://$id@203.0.113.9:443?security=tls").any { it.field == "sni" })
        assertEquals("front.example.net", ok("vless://$id@203.0.113.9:443?security=tls&sni=front.example.net").profile.tls!!.serverName)
    }

    @Test
    fun aLinkWithoutSecurityIsAcceptedWithAWarning() {
        val r = ok("vless://$id@example.org:443")
        assertEquals(listOf(XrayIssueCode.WARN_NO_TRANSPORT_SECURITY), r.warnings.map { it.code })
        assertEquals(XraySecurity.NONE, r.profile.security)
    }

    @Test
    fun unknownParametersAreWarnedAboutAndIgnored() {
        val r = ok("vless://$id@example.org:443?security=tls&mux=1")
        assertTrue(r.warnings.any { it.code == XrayIssueCode.WARN_UNKNOWN_PARAMETER })
    }

    @Test
    fun refusesWhatItCannotRunSafely() {
        val cases = mapOf(
            "other scheme" to "vmess://abc",
            "no id" to "vless://example.org:443",
            "bad uuid" to "vless://not-a-uuid@example.org:443",
            "no port" to "vless://$id@example.org",
            "port zero" to "vless://$id@example.org:0",
            "port too big" to "vless://$id@example.org:65536",
            "port text" to "vless://$id@example.org:44x",
            "bad host" to "vless://$id@exa_mple.org:443",
            "ipv6 without bracket port" to "vless://$id@[2001:db8::1]443",
            "unknown transport" to "vless://$id@example.org:443?type=grpc&security=tls",
            "unknown security" to "vless://$id@example.org:443?security=xtls",
            "encryption" to "vless://$id@example.org:443?encryption=aes&security=tls",
            "header type" to "vless://$id@example.org:443?security=tls&headerType=http",
            "insecure certificates" to "vless://$id@example.org:443?security=tls&allowInsecure=1",
            "bad flow" to "vless://$id@example.org:443?security=tls&flow=xtls-rprx-direct",
            "vision without security" to "vless://$id@example.org:443?flow=xtls-rprx-vision",
            "vision over ws" to "vless://$id@example.org:443?type=ws&security=tls&flow=xtls-rprx-vision",
            "bad fingerprint" to "vless://$id@example.org:443?security=tls&fp=curl",
            "bad alpn" to "vless://$id@example.org:443?security=tls&alpn=h3",
            "reality without key" to "vless://$id@example.org:443?security=reality&sni=a.example.net",
            "reality short key" to "vless://$id@example.org:443?security=reality&sni=a.example.net&pbk=abc",
            "reality odd short id" to "vless://$id@example.org:443?security=reality&sni=a.example.net&pbk=$pbk&sid=abc",
            "reality long short id" to "vless://$id@example.org:443?security=reality&sni=a.example.net&pbk=$pbk&sid=${"ab".repeat(9)}",
            "reality bad short id" to "vless://$id@example.org:443?security=reality&sni=a.example.net&pbk=$pbk&sid=zz",
            "reality without sni" to "vless://$id@example.org:443?security=reality&pbk=$pbk",
            "ws path" to "vless://$id@example.org:443?type=ws&security=tls&path=nope",
            "duplicate parameter" to "vless://$id@example.org:443?security=tls&security=none",
            "bad percent" to "vless://$id@example.org:443?security=tls&sni=%zz",
            "truncated percent" to "vless://$id@example.org:443?security=tls&sni=a%2",
            "space" to "vless://$id@example.org:443?security=tls&sni=a b",
            "control char" to "vless://$id@example.org:443\u0007",
        )
        for ((name, link) in cases) {
            val result = XrayLinkParser.parse("p", "n", link)
            assertTrue("$name must be refused", result is XrayParseOutcome.Failure)
        }
    }

    @Test
    fun refusesALinkThatIsTooLong() {
        val issues = bad("vless://$id@example.org:443?path=" + "a".repeat(5000))
        assertEquals(XrayIssueCode.TOO_LARGE, issues.single().code)
    }

    @Test
    fun noMessageQuotesAnythingFromTheLink() {
        val secretish = "SECRETISH-VALUE-9876"
        val links = listOf(
            "vless://$secretish@$secretish:443?security=tls&sni=$secretish&fp=$secretish",
            "vless://$id@example.org:443?type=$secretish&security=$secretish&flow=$secretish&encryption=$secretish",
            "vless://$id@example.org:443?security=tls&alpn=$secretish&allowInsecure=$secretish&$secretish=1",
            "vless://$id@example.org:443?security=reality&sni=$secretish&pbk=$secretish&sid=$secretish&spx=$secretish",
            "vless://$id@$secretish",
        )
        for (link in links) {
            val all = when (val r = XrayLinkParser.parse("p", "n", link)) {
                is XrayParseOutcome.Failure -> r.issues
                is XrayParseOutcome.Success -> r.warnings
            }
            for (i in all) {
                assertFalse("quotes the link: $i", (i.message + i.field).contains(secretish, ignoreCase = true))
                assertFalse((i.message + i.field).contains(id))
            }
        }
    }

    @Test
    fun theProfileNeverPrintsItsUserId() {
        val p = ok(reality).profile
        assertFalse(p.toString().contains(id))
        assertEquals(listOf(id), p.secretValues())
    }

    @Test
    fun aNameIsCleanedAndLimited() {
        assertEquals("a".repeat(64), ok("vless://$id@example.org:443#" + "a".repeat(200)).profile.name)
        assertEquals("Default", ok("vless://$id@example.org:443#").profile.name)
        assertNotNull(bad("vless://$id@example.org:443#%zz"))
    }
}
