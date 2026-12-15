package org.netplatform.engines.wireguard


import java.io.IOException
import java.util.UUID

/** What the profile list shows. [name] is null when the profile cannot be read. */
data class ProfileSummary(val id: String, val name: String?, val peerCount: Int, val corrupt: CorruptReason?)

sealed interface ImportResult {
    data class Imported(val id: String, val warnings: List<ConfigIssue>) : ImportResult
    data class Rejected(val issues: List<ConfigIssue>) : ImportResult
}

/** Import, list and delete, in terms the UI can show. Messages never contain secrets. */
class WireGuardProfileService(
    private val store: WireGuardProfileStore,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val maxProfiles: Int = MAX_PROFILES,
) {
    fun list(): List<ProfileSummary> = store.list().map {
        when (it) {
            is StoredProfile.Loaded -> ProfileSummary(it.id, it.profile.name, it.profile.peers.size, null)
            is StoredProfile.Corrupt -> ProfileSummary(it.id, null, 0, it.reason)
        }
    }

    /** Parses [text] as untrusted input and stores the profile only if it is valid. */
    fun import(name: String, text: String): ImportResult {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_NAME_LENGTH || trimmed.any { it.isISOControl() }) {
            return ImportResult.Rejected(
                listOf(ConfigIssue(IssueCode.MISSING_FIELD, null, "Name", "Give the profile a name of up to $MAX_NAME_LENGTH characters")),
            )
        }
        if (store.list().size >= maxProfiles) {
            return ImportResult.Rejected(
                listOf(ConfigIssue(IssueCode.TOO_MANY_PROFILES, null, null, "At most $maxProfiles profiles can be stored")),
            )
        }
        return when (val parsed = WireGuardConfigParser.parse(newId(), trimmed, text)) {
            is ParseOutcome.Failure -> ImportResult.Rejected(parsed.issues)
            is ParseOutcome.Success -> try {
                store.save(parsed.profile)
                ImportResult.Imported(parsed.profile.profileId, parsed.warnings)
            } catch (_: IOException) {
                ImportResult.Rejected(listOf(ConfigIssue(IssueCode.STORAGE_FAILURE, null, null, "The profile could not be saved")))
            }
        }
    }

    fun delete(id: String): Boolean = store.delete(id)

    companion object {
        const val MAX_PROFILES = 100
        const val MAX_NAME_LENGTH = 64
    }
}
