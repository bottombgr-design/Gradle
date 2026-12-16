package org.netplatform.engines.wireguard


import org.netplatform.core.common.IpLiteral
import org.netplatform.core.common.IpPrefix
import org.netplatform.core.security.Secret

sealed interface ParseOutcome {
    data class Success(val profile: WireGuardProfile, val warnings: List<ConfigIssue>) : ParseOutcome
    data class Failure(val issues: List<ConfigIssue>) : ParseOutcome
}

/**
 * Reads the wg-quick text format as untrusted input. It never executes anything: directives
 * that run commands are rejected, unknown keys are rejected, and size is limited. Messages
 * name keys and lines, never values.
 */
object WireGuardConfigParser {
    const val MAX_BYTES = 64 * 1024
    const val MAX_LINES = 2_000

    private val interfaceKeys = setOf("privatekey", "address", "dns", "mtu", "listenport")
    private val peerKeys = setOf("publickey", "presharedkey", "endpoint", "allowedips", "persistentkeepalive")
    private val commandKeys = setOf("preup", "postup", "predown", "postdown")
    private val multiValueKeys = setOf("address", "dns", "allowedips")

    private class Entry(val line: Int, val value: String)
    private class Section(val isPeer: Boolean, val line: Int) {
        val values = LinkedHashMap<String, MutableList<Entry>>()
    }

    fun parse(profileId: String, name: String, text: String): ParseOutcome {
        if (text.toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
            return fail(ConfigIssue(IssueCode.TOO_LARGE, null, null, "Configuration is larger than $MAX_BYTES bytes"))
        }
        val lines = text.split('\n')
        if (lines.size > MAX_LINES) {
            return fail(ConfigIssue(IssueCode.TOO_LARGE, null, null, "Configuration has more than $MAX_LINES lines"))
        }
        val issues = mutableListOf<ConfigIssue>()
        val sections = mutableListOf<Section>()
        var current: Section? = null

        lines.forEachIndexed { index, raw ->
            val number = index + 1
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachIndexed
            if (line.startsWith("[")) {
                current = when (line.lowercase()) {
                    "[interface]" -> Section(false, number)
                    "[peer]" -> Section(true, number)
                    else -> {
                        issues += ConfigIssue(IssueCode.SYNTAX_ERROR, number, null, "Unknown section header")
                        null
                    }
                }?.also { sections += it }
                return@forEachIndexed
            }
            val section = current
            if (section == null) {
                issues += ConfigIssue(IssueCode.SYNTAX_ERROR, number, null, "Setting outside of a section")
                return@forEachIndexed
            }
            val eq = line.indexOf('=')
            if (eq <= 0) {
                issues += ConfigIssue(IssueCode.SYNTAX_ERROR, number, null, "Expected key = value")
                return@forEachIndexed
            }
            val key = line.substring(0, eq).trim()
            val lower = key.lowercase()
            val value = line.substring(eq + 1).trim()
            val allowed = if (section.isPeer) peerKeys else interfaceKeys
            when {
                lower in commandKeys ->
                    issues += ConfigIssue(IssueCode.FORBIDDEN_DIRECTIVE, number, key, "$key runs commands and is never accepted")
                lower !in allowed ->
                    issues += ConfigIssue(IssueCode.UNSUPPORTED_KEY, number, key, "$key is not supported here")
                lower !in multiValueKeys && section.values.containsKey(lower) ->
                    issues += ConfigIssue(IssueCode.DUPLICATE_KEY, number, key, "$key appears more than once")
                else -> section.values.getOrPut(lower) { mutableListOf() } += Entry(number, value)
            }
        }

        val interfaces = sections.filter { !it.isPeer }
        val peerSections = sections.filter { it.isPeer }
        when {
            interfaces.isEmpty() -> issues += ConfigIssue(IssueCode.MISSING_SECTION, null, "Interface", "An [Interface] section is required")
            interfaces.size > 1 -> issues += ConfigIssue(IssueCode.DUPLICATE_KEY, interfaces[1].line, "Interface", "Only one [Interface] section is allowed")
        }
        if (peerSections.isEmpty()) issues += ConfigIssue(IssueCode.MISSING_SECTION, null, "Peer", "At least one [Peer] section is required")
        if (peerSections.size > WireGuardValidator.MAX_PEERS) {
            issues += ConfigIssue(IssueCode.TOO_MANY_PEERS, null, "Peer", "At most ${WireGuardValidator.MAX_PEERS} peers are supported")
        }
        if (interfaces.isEmpty() || issues.any { it.code == IssueCode.TOO_MANY_PEERS }) return ParseOutcome.Failure(issues)

        val iface = buildInterface(interfaces.first(), issues)
        val peers = peerSections.take(WireGuardValidator.MAX_PEERS).map { buildPeer(it, issues) }
        if (issues.isNotEmpty()) return ParseOutcome.Failure(issues)

        val profile = WireGuardProfile(profileId, name, iface, peers)
        // The profile-level checks catch what the line-level conversion cannot, such as duplicate peers.
        val problems = WireGuardValidator.errors(profile)
        if (problems.isNotEmpty()) return ParseOutcome.Failure(problems)
        return ParseOutcome.Success(profile, WireGuardValidator.warnings(profile))
    }

    private fun buildInterface(s: Section, issues: MutableList<ConfigIssue>): InterfaceConfig {
        val key = single(s, "privatekey", "PrivateKey", issues, required = true)
        if (key != null && !WireGuardValidator.isValidKey(key.value)) {
            issues += ConfigIssue(IssueCode.INVALID_VALUE, key.line, "PrivateKey", "PrivateKey must be a Base64 encoded 32-byte key")
        }
        val addresses = prefixes(s, "address", "Address", issues)
        if (addresses.isEmpty() && s.values["address"] == null) {
            issues += ConfigIssue(IssueCode.MISSING_FIELD, s.line, "Address", "At least one Address is required")
        }
        val dns = list(s, "dns").mapNotNull { e ->
            if (IpLiteral.isIp(e.value)) e.value else {
                issues += ConfigIssue(IssueCode.INVALID_VALUE, e.line, "DNS", "DNS entries must be IP addresses")
                null
            }
        }
        val mtu = integer(s, "mtu", "MTU", issues)
        val port = integer(s, "listenport", "ListenPort", issues)
        return InterfaceConfig(Secret(key?.value ?: ""), addresses, dns, mtu, port)
    }

    private fun buildPeer(s: Section, issues: MutableList<ConfigIssue>): PeerConfig {
        val publicKey = single(s, "publickey", "PublicKey", issues, required = true)
        val preshared = single(s, "presharedkey", "PresharedKey", issues, required = false)
        val endpoint = single(s, "endpoint", "Endpoint", issues, required = false)?.let { e ->
            WireGuardValidator.parseEndpoint(e.value) ?: run {
                issues += ConfigIssue(IssueCode.INVALID_VALUE, e.line, "Endpoint", "Endpoint must be host:port")
                null
            }
        }
        val allowed = prefixes(s, "allowedips", "AllowedIPs", issues)
        if (s.values["allowedips"] == null) {
            issues += ConfigIssue(IssueCode.MISSING_FIELD, s.line, "AllowedIPs", "AllowedIPs is required")
        }
        val keepalive = integer(s, "persistentkeepalive", "PersistentKeepalive", issues)
        return PeerConfig(publicKey?.value ?: "", preshared?.let { Secret(it.value) }, endpoint, allowed, keepalive)
    }

    private fun single(s: Section, key: String, label: String, issues: MutableList<ConfigIssue>, required: Boolean): Entry? {
        val entry = s.values[key]?.firstOrNull()
        if (entry == null && required) issues += ConfigIssue(IssueCode.MISSING_FIELD, s.line, label, "$label is required")
        return entry
    }

    private fun list(s: Section, key: String): List<Entry> =
        s.values[key].orEmpty().flatMap { e ->
            e.value.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { Entry(e.line, it) }
        }

    private fun prefixes(s: Section, key: String, label: String, issues: MutableList<ConfigIssue>): List<IpPrefix> =
        list(s, key).mapNotNull { e ->
            IpPrefix.parse(e.value) ?: run {
                issues += ConfigIssue(IssueCode.INVALID_VALUE, e.line, label, "$label contains an invalid address or prefix length")
                null
            }
        }

    private fun integer(s: Section, key: String, label: String, issues: MutableList<ConfigIssue>): Int? {
        val e = s.values[key]?.firstOrNull() ?: return null
        if (e.value.isEmpty() || e.value.length > 6 || !e.value.all { it.isDigit() }) {
            issues += ConfigIssue(IssueCode.INVALID_VALUE, e.line, label, "$label must be a whole number")
            return null
        }
        return e.value.toInt()
    }

    private fun fail(issue: ConfigIssue) = ParseOutcome.Failure(listOf(issue))
}
