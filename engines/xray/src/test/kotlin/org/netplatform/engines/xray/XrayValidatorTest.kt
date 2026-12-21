package org.netplatform.engines.xray

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netplatform.core.security.Secret

class XrayValidatorTest {
    private val good = XrayTestSupport.profile()

    private fun errors(p: XrayProfile) = XrayValidator.errors(p).map { it.message }

    @Test
    fun aParsedProfileIsValid() {
        assertEquals(emptyList<String>(), errors(good))
        assertEquals(emptyList<String>(), errors(XrayTestSupport.profile("vless://${XrayTestSupport.ID}@203.0.113.9:443?security=tls&sni=example.org")))
    }

    @Test
    fun aProfileWithoutSecurityWarns() {
        val p = XrayTestSupport.profile("vless://${XrayTestSupport.ID}@example.org:443")
        assertEquals(emptyList<String>(), errors(p))
        assertEquals(1, XrayValidator.warnings(p).size)
        assertTrue(XrayValidator.warnings(good).isEmpty())
    }

    @Test
    fun storedProfilesAreCheckedAgain() {
        assertTrue(errors(good.copy(server = XrayServer("bad host", 443))).isNotEmpty())
        assertTrue(errors(good.copy(server = XrayServer("example.org", 0))).isNotEmpty())
        assertTrue(errors(good.copy(userId = Secret("not-a-uuid"))).isNotEmpty())
        assertTrue(errors(good.copy(reality = good.reality!!.copy(publicKey = "short"))).isNotEmpty())
        assertTrue(errors(good.copy(reality = good.reality!!.copy(shortId = "abc"))).isNotEmpty())
        assertTrue(errors(good.copy(reality = null)).isNotEmpty())
        assertTrue(errors(good.copy(tls = XrayTls("example.org", "chrome", emptyList()))).isNotEmpty())
        assertTrue(errors(good.copy(security = XraySecurity.NONE)).isNotEmpty())
        assertTrue(errors(good.copy(network = XrayNetwork.WEBSOCKET)).isNotEmpty())
        assertTrue(errors(good.copy(webSocket = XrayWebSocket("/", null))).isNotEmpty())
        assertTrue(errors(good.copy(network = XrayNetwork.WEBSOCKET, webSocket = XrayWebSocket("/", null))).isNotEmpty()) // vision over ws
        assertTrue(errors(good.copy(profileId = " ")).isNotEmpty())
    }
}
