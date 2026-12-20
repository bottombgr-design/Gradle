package org.netplatform.engines.xray

import java.io.IOException
import java.util.UUID
import org.netplatform.core.common.IpPrefix

/** What the profile list shows. [name] is null when the profile cannot be read. */
data class XrayProfileSummary(
    val id: String,
    val name: String?,
    val host: String?,
    val security: XraySecurity?,
    val corrupt: XrayCorruptReason?,
)

sealed interface XrayImportResult {
    data class Imported(val id: String, val warnings: List<XrayIssue>) : XrayImportResult
    data class Rejected(val issues: List<XrayIssue>) : XrayImportResult
}

sealed interface XrayRoutesResult {
    data class Parsed(val routes: List<IpPrefix>) : XrayRoutesResult

    /** [message] never repeats the text that was typed. */
    data class Invalid(val message: String) : XrayRoutesResult
}

/** Import, list and delete, in terms the UI can show. Messages never contain secrets. */
class XrayProfileService(
    private val store: XrayProfileStore,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val maxProfiles: Int = MAX_PROFILES,
) {
    fun list(): List<XrayProfileSummary> = store.list().map {
        when (it) {
            is StoredXrayProfile.Loaded -> XrayProfileSummary(it.id, it.profile.name, it.profile.server.host, it.profile.security, null)
            is StoredXrayProfile.Corrupt -> XrayProfileSummary(it.id, null, null, null, it.reason)
        }
    }

    /** The stored profile, or null if it is missing or cannot be read. */
    fun load(id: String): XrayProfile? = (store.load(id) as? StoredXrayProfile.Loaded)?.profile

    /** Parses [link] as untrusted input and stores the profile only if it is valid. */
    fun import(name: String, link: String): XrayImportResult {
        val trimmed = name.trim()
        if (trimmed.length > MAX_NAME_LENGTH || trimmed.any { it.isISOControl() }) {
            return XrayImportResult.Rejected(
                listOf(XrayIssue(XrayIssueCode.INVALID_VALUE, "name", "The name can have up to $MAX_NAME_LENGTH characters and no control characters")),
            )
        }
        if (store.list().size >= maxProfiles) {
            return XrayImportResult.Rejected(
                listOf(XrayIssue(XrayIssueCode.TOO_MANY_PROFILES, null, "At most $maxProfiles profiles can be stored")),
            )
        }
        // A blank name keeps the one in the link, or a default.
        val parsed = XrayLinkParser.parse(newId(), trimmed.ifEmpty { DEFAULT_NAME }, link)
        return when (parsed) {
            is XrayParseOutcome.Failure -> XrayImportResult.Rejected(parsed.issues)
            is XrayParseOutcome.Success -> {
                val profile = if (trimmed.isEmpty()) parsed.profile else parsed.profile.copy(name = trimmed)
                try {
                    store.save(profile)
                    XrayImportResult.Imported(profile.profileId, parsed.warnings)
                } catch (_: IOException) {
                    XrayImportResult.Rejected(listOf(XrayIssue(XrayIssueCode.STORAGE_FAILURE, null, "The profile could not be saved")))
                }
            }
        }
    }

    fun delete(id: String): Boolean = store.delete(id)

    companion object {
        const val MAX_PROFILES = 100
        const val MAX_NAME_LENGTH = 64
        const val MAX_ROUTES = 32
        const val DEFAULT_NAME = "Xray profile"

        /**
         * Destinations to send through the tunnel, one per line or separated by commas or spaces.
         * Whether they are narrow enough is decided later by the tunnel rules, not here.
         */
        fun parseRoutes(text: String): XrayRoutesResult {
            val parts = text.split('\n', ',', ' ', '\t', '\r').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isEmpty()) return XrayRoutesResult.Invalid("Enter at least one destination, such as 198.51.100.0/24")
            if (parts.size > MAX_ROUTES) return XrayRoutesResult.Invalid("At most $MAX_ROUTES destinations are supported")
            val routes = parts.map { IpPrefix.parse(it) ?: return XrayRoutesResult.Invalid("A destination is not a valid address or range") }
            return XrayRoutesResult.Parsed(routes.distinct())
        }
    }
}
