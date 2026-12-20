package org.netplatform.engines.xray

import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.netplatform.core.security.AesGcmCipher
import org.netplatform.core.security.Secret

class XrayProfileStoreTest {
    private lateinit var dir: File
    private fun newKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val key = newKey()
    private lateinit var store: XrayProfileStore

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("xrstore").toFile()
        store = XrayProfileStore(dir, AesGcmCipher(key))
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun profile(id: String, name: String = "Work") = XrayTestSupport.profile().copy(profileId = id, name = name)
    private fun fileOf(id: String) = File(dir, "$id.xrprofile")

    @Test
    fun saveAndLoadRoundTrip() {
        val p = profile("a1", "Work ☕ (ünïcode)")
        store.save(p)
        assertEquals(StoredXrayProfile.Loaded(p), store.load("a1"))
        assertEquals(listOf("a1"), store.list().map { it.id })
    }

    @Test
    fun savingAgainReplacesTheProfile() {
        store.save(profile("a1", "One"))
        store.save(profile("a1", "Two"))
        assertEquals("Two", ((store.load("a1")) as StoredXrayProfile.Loaded).profile.name)
        assertEquals(1, store.list().size)
    }

    @Test
    fun nothingReadableIsWrittenToDisk() {
        store.save(profile("a1", "Quite Recognisable Name"))
        val raw = String(fileOf("a1").readBytes(), Charsets.ISO_8859_1)
        listOf(XrayTestSupport.ID, XrayTestSupport.KEY, "vpn.example.com", "Quite Recognisable", "vless").forEach {
            assertFalse(it, raw.contains(it))
        }
        assertEquals(listOf("a1.xrprofile"), dir.list()!!.toList())
    }

    @Test
    fun missingProfilesAreNullAndUnsafeIdsAreRefused() {
        assertNull(store.load("nope"))
        assertNull(store.load("../x"))
        assertFalse(store.delete("../x"))
        assertThrows(IllegalArgumentException::class.java) { store.save(profile("../evil")) }
        assertThrows(IllegalArgumentException::class.java) { store.save(profile("")) }
    }

    @Test
    fun anInvalidProfileIsNotSaved() {
        val bad = profile("a1").copy(userId = Secret("not-a-uuid"))
        assertThrows(IllegalArgumentException::class.java) { store.save(bad) }
        assertEquals(0, dir.list()!!.size)
    }

    @Test
    fun damageIsReportedNeverRepaired() {
        store.save(profile("a1"))
        val bytes = fileOf("a1").readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 1).toByte()
        fileOf("a1").writeBytes(bytes)
        val c = store.load("a1") as StoredXrayProfile.Corrupt
        assertEquals(XrayCorruptReason.DECRYPTION_FAILED, c.reason)
        assertTrue(fileOf("a1").exists())
    }

    @Test
    fun aFileMovedToAnotherIdOrOpenedWithAnotherKeyCannotBeRead() {
        store.save(profile("a1"))
        fileOf("a1").copyTo(fileOf("b2"))
        assertEquals(XrayCorruptReason.DECRYPTION_FAILED, (store.load("b2") as StoredXrayProfile.Corrupt).reason)
        val other = XrayProfileStore(dir, AesGcmCipher(newKey()))
        assertTrue(other.load("a1") is StoredXrayProfile.Corrupt)
    }

    @Test
    fun contentThatDoesNotParseIsInvalidContentAndTempFilesAreIgnored() {
        val cipher = AesGcmCipher(key)
        val blob = cipher.encrypt("xrp1\nbmFtZQ==\nvless://broken".toByteArray(), "xray-profile:a1".toByteArray())
        fileOf("a1").writeBytes(blob)
        File(dir, "z9.tmp").writeBytes(byteArrayOf(1))
        assertEquals(XrayCorruptReason.INVALID_CONTENT, (store.load("a1") as StoredXrayProfile.Corrupt).reason)
        assertEquals(listOf("a1"), store.list().map { it.id })
    }

    @Test
    fun deleteRemovesTheFile() {
        store.save(profile("a1"))
        assertTrue(store.delete("a1"))
        assertFalse(fileOf("a1").exists())
        assertFalse(store.delete("a1"))
    }
}
