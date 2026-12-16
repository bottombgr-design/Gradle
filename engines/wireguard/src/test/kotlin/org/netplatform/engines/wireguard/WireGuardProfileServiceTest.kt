package org.netplatform.engines.wireguard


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
import org.netplatform.core.security.AesGcmCipher

class WireGuardProfileServiceTest {
    private lateinit var dir: File
    private var counter = 0
    private lateinit var service: WireGuardProfileService

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("wgsvc").toFile()
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        service = WireGuardProfileService(WireGuardProfileStore(dir, AesGcmCipher(key)), { "id-${++counter}" }, maxProfiles = 2)
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun importThenListThenDelete() {
        val result = service.import("  Home  ", TestProfiles.config()) as ImportResult.Imported
        assertEquals("id-1", result.id)
        assertTrue(result.warnings.isNotEmpty())
        assertEquals(listOf(ProfileSummary("id-1", "Home", 1, null)), service.list())
        assertTrue(service.delete("id-1"))
        assertTrue(service.list().isEmpty())
    }

    @Test
    fun rejectedImportsStoreNothingAndExplainWhy() {
        val bad = TestProfiles.config(iface = "PrivateKey = ${TestProfiles.PRIVATE}\nAddress = 10.0.0.2/32\nPostUp = reboot")
        val r = service.import("Bad", bad) as ImportResult.Rejected
        assertTrue(r.issues.any { it.code == IssueCode.FORBIDDEN_DIRECTIVE })
        assertTrue(service.list().isEmpty())
        assertEquals(0, dir.list()!!.size)
        assertFalse(r.issues.joinToString { it.message }.contains(TestProfiles.PRIVATE))
    }

    @Test
    fun namesAreChecked() {
        listOf("", "   ", "a".repeat(65), "bad\nname").forEach {
            val r = service.import(it, TestProfiles.config()) as ImportResult.Rejected
            assertEquals(IssueCode.MISSING_FIELD, r.issues.single().code)
        }
        assertTrue(service.list().isEmpty())
    }

    @Test
    fun theProfileLimitIsEnforced() {
        service.import("A", TestProfiles.config())
        service.import("B", TestProfiles.config())
        val r = service.import("C", TestProfiles.config()) as ImportResult.Rejected
        assertEquals(IssueCode.TOO_MANY_PROFILES, r.issues.single().code)
        assertEquals(2, service.list().size)
    }

    @Test
    fun corruptProfilesAreListedWithoutDetails() {
        service.import("A", TestProfiles.config())
        File(dir, "id-1.wgprofile").writeBytes(ByteArray(40))
        val row = service.list().single()
        assertEquals(CorruptReason.DECRYPTION_FAILED, row.corrupt)
        assertNull(row.name)
        // A corrupt profile can still be removed, which frees its slot.
        assertTrue(service.delete("id-1"))
    }
}
