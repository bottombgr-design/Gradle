package org.netplatform.core.engineapi.dispatch

/**
 * Remembers which engine each flow was given to, so later packets and the answers use the same
 * one. It is bounded: at most [maxFlows] entries (the least recently used goes first) and an
 * entry unused for [idleMillis] is forgotten. Not thread-safe; the caller holds a lock.
 */
internal class FlowTable(private val maxFlows: Int, private val idleMillis: Long) {
    private class Entry(val laneId: String, var lastSeenMillis: Long)

    private val entries = object : LinkedHashMap<FlowKey, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<FlowKey, Entry>?): Boolean {
            val full = size > maxFlows
            if (full) evictions++
            return full
        }
    }

    var evictions = 0L
        private set

    val size: Int get() = entries.size

    /** The engine for [key], refreshing it, or null if unknown or idle for too long. */
    fun lookup(key: FlowKey, nowMillis: Long): String? {
        val entry = entries[key] ?: return null
        if (nowMillis - entry.lastSeenMillis > idleMillis) {
            entries.remove(key)
            return null
        }
        entry.lastSeenMillis = nowMillis
        return entry.laneId
    }

    fun put(key: FlowKey, laneId: String, nowMillis: Long) {
        entries[key] = Entry(laneId, nowMillis)
    }
}
