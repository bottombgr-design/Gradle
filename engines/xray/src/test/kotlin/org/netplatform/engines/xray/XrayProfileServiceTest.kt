package org.netplatform.engines.xray

import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.netplatform.core.common.IpPrefix
import org.netplatform.core.security.AesGcmCipher

class XrayProfileServiceTest {
    private lateinit var dir: File
    private var counter = 0
    private lateinit var service: XrayProfileService
    private val link = "vless://${XrayTestSupport.ID}@vpn.example.com:443?security=tls&sni=vpn.example.com"

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("xrsvc").toFile()
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        service = XrayProfileService(XrayProfileStore(dir, AesGcmCipher(key)), { "id-${++counter}" }, maxProfiles = 2)
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun importThenListThenLoadThenDelete() {
        val r = service.import("  Work  ", link) as XrayImportResult.Imported
        assertEquals("id-1", r.id)
        assertEquals(listOf(XrayProfileSummary("id-1", "Work", "vpn.example.com", XraySecurity.TLS, null)), service.list())
        assertEquals("Work", service.load("id-1")!!.name)
        assertTrue(service.delete("id-1"))
        assertTrue(service.list().isEmpty())
        assertNull(service.load("id-1"))
    }

    @Test
    fun aBlankNameUsesTheNameInTheLinkOrADefault() {
        service.import("", "$link#From%20Link")
        service.import(" ", link)
        assertEquals(listOf("From Link", XrayProfileService.DEFAULT_NAME), service.list().map { it.name })
    }

    @Test
    fun anImportWithWarningsReportsThem() {
        val r = service.import("Plain", "vless://${XrayTestSupport.ID}@example.org:80") as XrayImportResult.Imported
        assertTrue(r.warnings.isNotEmpty())
    }

    @Test
    fun badInputIsRejectedWithoutQuotingItAndNothingIsStored() {
        val secret = "ffffffff-ffff-ffff-ffff-ffffffffffff"
        val r = service.import("x", "vless://$secret@bad host:443?security=bogus") as XrayImportResult.Rejected
        assertTrue(r.issues.isNotEmpty())
        assertFalse(r.issues.joinToString { it.message }.contains(secret))
        assertTrue(service.import("x", "https://example.org") is XrayImportResult.Rejected)
        assertTrue(service.import("bad\u0000name", link) is XrayImportResult.Rejected)
        assertTrue(service.import("n".repeat(65), link) is XrayImportResult.Rejected)
        assertTrue(service.list().isEmpty())
    }

    @Test
    fun theNumberOfProfilesIsLimited() {
        service.import("a", link)
        service.import("b", link)
        val r = service.import("c", link) as XrayImportResult.Rejected
        assertEquals(XrayIssueCode.TOO_MANY_PROFILES, r.issues.single().code)
    }

    @Test
    fun aDamagedFileIsListedAsCorruptWithoutAName() {
        service.import("a", link)
        val f = File(dir, "id-1.xrprofile")
        f.writeBytes(f.readBytes().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 1).toByte() })
        val s = service.list().single()
        assertEquals(XrayCorruptReason.DECRYPTION_FAILED, s.corrupt)
        assertNull(s.name)
        assertNull(service.load("id-1"))
    }

    @Test
    fun routesAreParsedStrictly() {
        val ok = XrayProfileService.parseRoutes("198.51.100.0/24, 10.0.0.5\n2001:db8::/32 198.51.100.0/24") as XrayRoutesResult.Parsed
        assertEquals(listOf(IpPrefix("198.51.100.0", 24), IpPrefix("10.0.0.5", 32), IpPrefix("2001:db8::", 32)), ok.routes)
        for (bad in listOf("", "  ", "example.org", "10.0.0.0/33", "10.0.0.0/x", "999.1.1.1")) {
            val r = XrayProfileService.parseRoutes(bad)
            assertTrue(bad, r is XrayRoutesResult.Invalid)
            if (bad.isNotBlank()) assertFalse((r as XrayRoutesResult.Invalid).message.contains(bad))
        }
        assertTrue(XrayProfileService.parseRoutes((1..33).joinToString(" ") { "10.0.0.$it" }) is XrayRoutesResult.Invalid)
    }
}
