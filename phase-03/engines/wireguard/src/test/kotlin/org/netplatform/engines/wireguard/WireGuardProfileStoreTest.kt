package org.netplatform.engines.wireguard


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

class WireGuardProfileStoreTest {
    private lateinit var dir: File
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private lateinit var store: WireGuardProfileStore

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("wgstore").toFile()
        store = WireGuardProfileStore(dir, AesGcmCipher(key))
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun profile(id: String, name: String = "Home") =
        TestProfiles.profile().copy(profileId = id, name = name)

    private fun fileOf(id: String) = File(dir, "$id.wgprofile")

    @Test
    fun saveAndLoadRoundTrip() {
        val p = profile("a1", "Home ☕ (ünïcode)")
        store.save(p)
        assertEquals(StoredProfile.Loaded(p), store.load("a1"))
    }

    @Test
    fun nothingReadableIsWrittenToDisk() {
        store.save(profile("a1", "Quite Recognisable Name"))
        val raw = String(fileOf("a1").readBytes(), Charsets.ISO_8859_1)
        listOf(TestProfiles.PRIVATE, TestProfiles.PEER, "203.0.113.5", "Quite Recognisable", "[Interface]").forEach {
            assertFalse(it, raw.contains(it))
        }
    }

    @Test
    fun overwriteReplacesAndLeavesNoTemporaryFiles() {
        store.save(profile("a1", "One"))
        store.save(profile("a1", "Two"))
        assertEquals("Two", (store.load("a1") as StoredProfile.Loaded).profile.name)
        assertEquals(listOf("a1.wgprofile"), dir.list()!!.toList())
    }

    @Test
    fun listIsSortedAndMissingIsNull() {
        store.save(profile("b"))
        store.save(profile("a"))
        assertEquals(listOf("a", "b"), store.list().map { it.id })
        assertNull(store.load("zzz"))
    }

    @Test
    fun unsafeIdsAreRefusedEverywhere() {
        listOf("../evil", "a/b", "a.b", "", "a b", "x".repeat(65), "..").forEach {
            assertFalse(it, WireGuardProfileStore.isSafeId(it))
            assertThrows(IllegalArgumentException::class.java) { store.save(profile(it)) }
            assertNull(store.load(it))
            assertFalse(store.delete(it))
        }
        assertEquals(0, dir.list()!!.size)
    }

    @Test
    fun invalidProfilesAreNotSaved() {
        val bad = profile("a1").let { it.copy(iface = it.iface.copy(mtu = 5)) }
        assertThrows(IllegalArgumentException::class.java) { store.save(bad) }
        assertEquals(0, dir.list()!!.size)
    }

    @Test
    fun tamperedFilesAreReportedCorruptNotLoaded() {
        store.save(profile("a1"))
        val f = fileOf("a1")
        f.writeBytes(f.readBytes().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 1).toByte() })
        assertEquals(StoredProfile.Corrupt("a1", CorruptReason.DECRYPTION_FAILED), store.load("a1"))
        f.writeBytes(ByteArray(3))
        assertEquals(StoredProfile.Corrupt("a1", CorruptReason.DECRYPTION_FAILED), store.load("a1"))
    }

    @Test
    fun aFileMovedToAnotherIdCannotBeLoaded() {
        store.save(profile("a1"))
        fileOf("a1").copyTo(fileOf("b2"))
        assertTrue(store.load("a1") is StoredProfile.Loaded)
        assertEquals(StoredProfile.Corrupt("b2", CorruptReason.DECRYPTION_FAILED), store.load("b2"))
    }

    @Test
    fun aLostKeyMakesEveryProfileCorruptButListingStillWorks() {
        store.save(profile("a1"))
        store.save(profile("a2"))
        val other = WireGuardProfileStore(dir, AesGcmCipher(KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()))
        assertEquals(
            listOf(CorruptReason.DECRYPTION_FAILED, CorruptReason.DECRYPTION_FAILED),
            other.list().map { (it as StoredProfile.Corrupt).reason },
        )
    }

    @Test
    fun wellEncryptedButInvalidContentIsCorrupt() {
        val cipher = AesGcmCipher(key)
        fileOf("a1").writeBytes(cipher.encrypt("wgp1\nAAAA\n[Interface]\nPostUp = rm -rf /".toByteArray(), "wireguard-profile:a1".toByteArray()))
        fileOf("a2").writeBytes(cipher.encrypt("not our format".toByteArray(), "wireguard-profile:a2".toByteArray()))
        assertEquals(StoredProfile.Corrupt("a1", CorruptReason.INVALID_CONTENT), store.load("a1"))
        assertEquals(StoredProfile.Corrupt("a2", CorruptReason.INVALID_CONTENT), store.load("a2"))
    }

    @Test
    fun deleteRemovesTheFileAndReportsMissing() {
        store.save(profile("a1"))
        assertTrue(store.delete("a1"))
        assertFalse(fileOf("a1").exists())
        assertFalse(store.delete("a1"))
        assertNull(store.load("a1"))
    }

    @Test
    fun strayFilesAreIgnoredByList() {
        store.save(profile("a1"))
        File(dir, "notes.txt").writeText("x")
        File(dir, "bad name.wgprofile").writeText("x")
        assertEquals(listOf("a1"), store.list().map { it.id })
    }
}
