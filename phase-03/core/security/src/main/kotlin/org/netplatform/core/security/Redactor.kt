package org.netplatform.core.security


/**
 * Removes secrets from text before it is logged, shown or exported. It is a safety net:
 * values that are known to be secret should be held in [Secret] and passed as [knownSecrets].
 */
object Redactor {
    const val MASK = "[REDACTED]"

    /** Known secrets shorter than this are not masked, because that would mangle ordinary text. */
    const val MIN_KNOWN_SECRET_LENGTH = 4

    private val keyedValue = Regex(
        """(?i)\b(private[-_ ]?key|preshared[-_ ]?key|password|passwd|secret|token|api[-_ ]?key)\b(\s*[=:]\s*)[^\s,;&]+""",
    )
    private val authorization = Regex("""(?i)(authorization\s*[:=]\s*)(bearer\s+|basic\s+)?\S+""")
    private val urlUserInfo = Regex("""(?i)([a-z][a-z0-9+.-]*://)[^/\s:@]+:[^/\s@]+@""")
    private val urlParameter = Regex("""(?i)([?&](?:token|key|password|secret|auth)=)[^&\s]+""")
    private val base64Key = Regex("""(?<![A-Za-z0-9+/])[A-Za-z0-9+/]{43}=(?![A-Za-z0-9+/=])""")

    fun redact(text: String, knownSecrets: Collection<String> = emptyList()): String {
        var out = text
        knownSecrets
            .filter { it.length >= MIN_KNOWN_SECRET_LENGTH }
            .sortedByDescending { it.length }
            .forEach { out = out.replace(it, MASK) }
        out = authorization.replace(out) { it.groupValues[1] + MASK }
        out = keyedValue.replace(out) { it.groupValues[1] + it.groupValues[2] + MASK }
        out = urlUserInfo.replace(out) { it.groupValues[1] + MASK + "@" }
        out = urlParameter.replace(out) { it.groupValues[1] + MASK }
        out = base64Key.replace(out, MASK)
        return out
    }
}
