package org.netplatform.core.engineapi

import org.netplatform.core.security.Redactor

enum class LogLevel { DEBUG, INFO, WARNING, ERROR }

data class LogEntry(
    val timeMillis: Long,
    val level: LogLevel,
    val source: String,
    val message: String,
)

/**
 * A bounded, in-memory log. Every message is redacted when it is added, so nothing that is
 * shown or exported can contain a secret that [Redactor] recognises. It never touches disk
 * and never holds packet contents: callers pass short human-readable events only.
 *
 * The oldest entries are dropped when [capacity] is reached; messages are cut at
 * [MAX_MESSAGE_LENGTH] characters.
 */
class EngineLog(
    private val capacity: Int = DEFAULT_CAPACITY,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    init {
        require(capacity in 1..MAX_CAPACITY) { "capacity must be 1..$MAX_CAPACITY" }
    }

    private val lock = Any()
    private val entries = ArrayDeque<LogEntry>()

    fun add(level: LogLevel, source: String, message: String, knownSecrets: Collection<String> = emptyList()) {
        val safe = Redactor.redact(message, knownSecrets)
            .replace('\n', ' ')
            .replace('\r', ' ')
            .take(MAX_MESSAGE_LENGTH)
        val entry = LogEntry(clock(), level, Redactor.redact(source).take(MAX_SOURCE_LENGTH), safe)
        synchronized(lock) {
            if (entries.size == capacity) entries.removeFirst()
            entries.addLast(entry)
        }
    }

    fun snapshot(): List<LogEntry> = synchronized(lock) { entries.toList() }

    fun clear() = synchronized(lock) { entries.clear() }

    /** Plain-text export for the user. Already redacted; one line per entry, oldest first. */
    fun exportText(): String = snapshot().joinToString("\n") { "${it.timeMillis} ${it.level} ${it.source}: ${it.message}" }

    companion object {
        const val DEFAULT_CAPACITY = 500
        const val MAX_CAPACITY = 5000
        const val MAX_MESSAGE_LENGTH = 300
        const val MAX_SOURCE_LENGTH = 40
    }
}
