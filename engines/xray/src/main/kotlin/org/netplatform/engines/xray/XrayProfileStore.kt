package org.netplatform.engines.xray

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64
import org.netplatform.core.security.CipherException
import org.netplatform.core.security.SecretCipher

sealed interface StoredXrayProfile {
    val id: String

    data class Loaded(val profile: XrayProfile) : StoredXrayProfile {
        override val id: String get() = profile.profileId
    }

    /** The file exists but cannot be used. It never carries file contents. */
    data class Corrupt(override val id: String, val reason: XrayCorruptReason) : StoredXrayProfile
}

enum class XrayCorruptReason { UNREADABLE, DECRYPTION_FAILED, INVALID_CONTENT }

/**
 * Encrypted storage for Xray profiles, one file each, built like the WireGuard store: nothing
 * readable is stored (not even the name), the profile id is bound into the encryption, stored
 * data goes through the strict parser again on load, and a broken file is reported, never
 * silently dropped or repaired.
 */
class XrayProfileStore(private val directory: File, private val cipher: SecretCipher) {
    private val lock = Any()

    init {
        directory.mkdirs()
        require(directory.isDirectory) { "Profile directory is not usable" }
    }

    /** Fails if the id is unsafe, the profile is invalid, or the write fails. */
    fun save(profile: XrayProfile) {
        requireSafeId(profile.profileId)
        val errors = XrayValidator.errors(profile)
        require(errors.isEmpty()) { "Profile is invalid: ${errors.joinToString { it.message }}" }
        val plain = encode(profile)
        val blob = try {
            cipher.encrypt(plain, aad(profile.profileId))
        } finally {
            plain.fill(0)
        }
        synchronized(lock) {
            val target = fileFor(profile.profileId)
            val temp = File(directory, "${profile.profileId}$TEMP_SUFFIX")
            try {
                temp.writeBytes(blob)
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally {
                temp.delete()
            }
        }
    }

    /** Null if no such profile exists. */
    fun load(id: String): StoredXrayProfile? {
        if (!isSafeId(id)) return null
        synchronized(lock) {
            val file = fileFor(id)
            if (!file.isFile) return null
            return read(id, file)
        }
    }

    /** Every stored profile in id order, with broken ones reported as [StoredXrayProfile.Corrupt]. */
    fun list(): List<StoredXrayProfile> = synchronized(lock) {
        directory.listFiles { f -> f.isFile && f.name.endsWith(SUFFIX) }.orEmpty()
            .map { it.name.removeSuffix(SUFFIX) }
            .filter(::isSafeId)
            .sorted()
            .map { read(it, fileFor(it)) }
    }

    /**
     * Overwrites the file before removing it. This is best effort: flash storage may keep old
     * blocks, so the real protection is that the content is encrypted with a key that never
     * leaves the Keystore.
     */
    fun delete(id: String): Boolean {
        if (!isSafeId(id)) return false
        synchronized(lock) {
            val file = fileFor(id)
            if (!file.isFile) return false
            try {
                file.writeBytes(ByteArray(file.length().toInt()))
            } catch (_: IOException) {
                // Removing the file below still matters more than the overwrite.
            }
            return file.delete()
        }
    }

    private fun read(id: String, file: File): StoredXrayProfile {
        val blob = try {
            file.readBytes()
        } catch (_: IOException) {
            return StoredXrayProfile.Corrupt(id, XrayCorruptReason.UNREADABLE)
        }
        val plain = try {
            cipher.decrypt(blob, aad(id))
        } catch (_: CipherException) {
            return StoredXrayProfile.Corrupt(id, XrayCorruptReason.DECRYPTION_FAILED)
        }
        try {
            return decode(id, plain)?.let { StoredXrayProfile.Loaded(it) }
                ?: StoredXrayProfile.Corrupt(id, XrayCorruptReason.INVALID_CONTENT)
        } finally {
            plain.fill(0)
        }
    }

    private fun encode(profile: XrayProfile): ByteArray {
        val name = Base64.getEncoder().encodeToString(profile.name.toByteArray(Charsets.UTF_8))
        val link = XrayLinkExporter.export(profile, includeSecrets = true)
        return "$MAGIC\n$name\n$link".toByteArray(Charsets.UTF_8)
    }

    private fun decode(id: String, plain: ByteArray): XrayProfile? {
        val lines = plain.toString(Charsets.UTF_8).split('\n', limit = 3)
        if (lines.size < 3 || lines[0] != MAGIC) return null
        val name = try {
            String(Base64.getDecoder().decode(lines[1]), Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            return null
        }
        val profile = (XrayLinkParser.parse(id, name, lines[2]) as? XrayParseOutcome.Success)?.profile ?: return null
        return profile.copy(name = name)
    }

    private fun fileFor(id: String) = File(directory, id + SUFFIX)
    private fun aad(id: String) = "xray-profile:$id".toByteArray(Charsets.UTF_8)

    private fun requireSafeId(id: String) = require(isSafeId(id)) { "Unsafe profile id" }

    companion object {
        private const val SUFFIX = ".xrprofile"
        private const val TEMP_SUFFIX = ".tmp"
        private const val MAGIC = "xrp1"
        private val safeId = Regex("[A-Za-z0-9-]{1,64}")

        /** Ids become file names, so anything with a path character is refused. */
        fun isSafeId(id: String) = safeId.matches(id)
    }
}
