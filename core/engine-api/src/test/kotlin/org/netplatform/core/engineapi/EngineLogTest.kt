package org.netplatform.core.engineapi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.concurrent.thread

class EngineLogTest {
    private var now = 1000L
    private fun log(capacity: Int = 3) = EngineLog(capacity) { now++ }

    @Test fun keepsNewestEntriesWithinCapacity() {
        val l = log(3)
        (1..5).forEach { l.add(LogLevel.INFO, "wg", "event $it") }
        assertEquals(listOf("event 3", "event 4", "event 5"), l.snapshot().map { it.message })
    }

    @Test fun redactsKeysAndKnownSecretsOnAdd() {
        val l = log()
        val key = "yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk="
        l.add(LogLevel.ERROR, "wg", "bad config private_key=abc123 and $key and hunter2pass", listOf("hunter2pass"))
        val text = l.exportText()
        assertFalse(text.contains("abc123"))
        assertFalse(text.contains(key))
        assertFalse(text.contains("hunter2pass"))
        assertTrue(text.contains(Redactor_MASK))
    }

    @Test fun removesLineBreaksSoEntriesCannotForgeLines() {
        val l = log()
        l.add(LogLevel.INFO, "wg", "first\n9999 ERROR wg: forged")
        assertEquals(1, l.exportText().lines().size)
    }

    @Test fun truncatesLongMessages() {
        val l = log()
        l.add(LogLevel.INFO, "wg", "x".repeat(10_000))
        assertEquals(EngineLog.MAX_MESSAGE_LENGTH, l.snapshot().single().message.length)
    }

    @Test fun clearEmptiesTheLog() {
        val l = log()
        l.add(LogLevel.INFO, "wg", "a")
        l.clear()
        assertTrue(l.snapshot().isEmpty())
    }

    @Test fun rejectsBadCapacity() {
        listOf(0, -1, EngineLog.MAX_CAPACITY + 1).forEach {
            val r = runCatching { EngineLog(it) }
            assertTrue(r.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test fun safeUnderConcurrentWriters() {
        val l = EngineLog(100)
        val ts = (1..4).map { t -> thread { repeat(500) { l.add(LogLevel.DEBUG, "t$t", "m$it") } } }
        ts.forEach { it.join() }
        assertEquals(100, l.snapshot().size)
    }

    private companion object { const val Redactor_MASK = "[REDACTED]" }
}
