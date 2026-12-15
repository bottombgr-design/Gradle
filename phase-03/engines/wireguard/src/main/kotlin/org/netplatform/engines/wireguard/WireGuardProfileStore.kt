package org.netplatform.engines.wireguard


import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64
import org.netplatform.core.security.CipherException
import org.netplatform.core.security.SecretCipher

sealed interface StoredProfile {
    val id: String
    data class Loaded(val profile: WireGuardProfile) : StoredProfile {
        override val id: String get() = profile.profileId
    }

    /** The file exists but cannot be used. It never carries file contents. */
    data class Corrupt(override val id: String, val reason: CorruptReason) : StoredProfile
}

enum class CorruptReason { UNREADABLE, DECRYPTION_FAILED, INVALID_CONTENT }

/**
 * Encrypted storage for WireGuard profiles, one file each. Nothing readable is stored, not
 * even the profile name. The profile id is bound into the encryption, so a file cannot be
 * moved to another id. A broken file is reported, never silently dropped or repaired.
 */
class WireGuardProfileStore(private val directory: File, private val cipher: SecretCipher) {
    private val lock = Any()

    init {
        directory.mkdirs()
        require(directory.isDirectory) { "Profile directory is not usable" }
    }

    /** Fails if the id is unsafe, the profile is invalid, or the write fails. */
    fun save(profile: WireGuardProfile) {
        requireSafeId(profile.profileId)
        val errors = WireGuardValidator.errors(profile)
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
    fun load(id: String): StoredProfile? {
        if (!isSafeId(id)) return null
        synchronized(lock) {
            val file = fileFor(id)
            if (!file.isFile) return null
            return read(id, file)
        }
    }

    /** Every stored profile in id order, with broken ones reported as [StoredProfile.Corrupt]. */
    fun list(): List<StoredProfile> = synchronized(lock) {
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

    private fun read(id: String, file: File): StoredProfile {
        val blob = try {
            file.readBytes()
        } catch (_: IOException) {
            return StoredProfile.Corrupt(id, CorruptReason.UNREADABLE)
        }
        val plain = try {
            cipher.decrypt(blob, aad(id))
        } catch (_: CipherException) {
            return StoredProfile.Corrupt(id, CorruptReason.DECRYPTION_FAILED)
        }
        try {
            return decode(id, plain)?.let { StoredProfile.Loaded(it) }
                ?: StoredProfile.Corrupt(id, CorruptReason.INVALID_CONTENT)
        } finally {
            plain.fill(0)
        }
    }

    private fun encode(profile: WireGuardProfile): ByteArray {
        val name = Base64.getEncoder().encodeToString(profile.name.toByteArray(Charsets.UTF_8))
        val config = WireGuardConfigExporter.export(profile, includeSecrets = true)
        return "$MAGIC\n$name\n$config".toByteArray(Charsets.UTF_8)
    }

    // Goes through the strict parser again, so stored data is never trusted more than an import.
    private fun decode(id: String, plain: ByteArray): WireGuardProfile? {
        val text = plain.toString(Charsets.UTF_8)
        val lines = text.split('\n', limit = 3)
        if (lines.size < 3 || lines[0] != MAGIC) return null
        val name = try {
            String(Base64.getDecoder().decode(lines[1]), Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            return null
        }
        return (WireGuardConfigParser.parse(id, name, lines[2]) as? ParseOutcome.Success)?.profile
    }

    private fun fileFor(id: String) = File(directory, id + SUFFIX)
    private fun aad(id: String) = "wireguard-profile:$id".toByteArray(Charsets.UTF_8)

    private fun requireSafeId(id: String) = require(isSafeId(id)) { "Unsafe profile id" }

    companion object {
        private const val SUFFIX = ".wgprofile"
        private const val TEMP_SUFFIX = ".tmp"
        private const val MAGIC = "wgp1"
        private val safeId = Regex("[A-Za-z0-9-]{1,64}")

        /** Ids become file names, so anything with a path character is refused. */
        fun isSafeId(id: String) = safeId.matches(id)
    }
}
