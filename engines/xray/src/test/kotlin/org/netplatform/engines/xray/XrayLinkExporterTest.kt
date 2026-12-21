package org.netplatform.engines.xray

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XrayLinkExporterTest {
    private val id = XrayTestSupport.ID
    private val key = XrayTestSupport.KEY

    private val links = listOf(
        "vless://$id@vpn.example.com:443?security=reality&sni=front.example.net&pbk=$key&sid=ab12&flow=xtls-rprx-vision&spx=%2Fx",
        "vless://$id@203.0.113.9:8443?security=tls&sni=example.org&fp=firefox&alpn=h2%2Chttp%2F1.1",
        "vless://$id@example.org:443?type=ws&security=tls&path=%2Fa%20b%3Fq&host=cdn.example.org",
        "vless://$id@[2001:db8::7]:443?security=tls&sni=example.org",
        "vless://$id@example.org:80",
    )

    private fun parse(link: String) = (XrayLinkParser.parse("p1", "Name", link) as XrayParseOutcome.Success).profile

    @Test
    fun everyKindOfProfileSurvivesAnExportAndParse() {
        for (link in links) {
            val profile = parse(link)
            val back = parse(XrayLinkExporter.export(profile, includeSecrets = true))
            assertEquals(link, profile, back)
        }
    }

    @Test
    fun anExportForPeopleLeavesTheUserIdOut() {
        val text = XrayLinkExporter.export(parse(links[0]), includeSecrets = false)
        assertFalse(text.contains(id))
        assertTrue(text.contains("@vpn.example.com:443"))
        assertTrue(XrayLinkParser.parse("p", "n", text) is XrayParseOutcome.Success)
    }

    @Test
    fun theExportOfASecretProfileNeverCarriesAFragmentOrName() {
        val profile = parse("${links[0]}#My%20Name")
        assertEquals("My Name", profile.name)
        assertFalse(XrayLinkExporter.export(profile, true).contains('#'))
    }
}
