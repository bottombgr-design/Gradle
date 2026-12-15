package org.netplatform.core.tun


import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TunReaderTest {
    private object Eof
    private object Close

    /** Blocks like a real tunnel until a packet, an error, end of stream or close arrives. */
    private class ScriptedInput : InputStream() {
        private val queue = LinkedBlockingQueue<Any>()
        fun packet(p: ByteArray) = queue.put(p)
        fun fail(e: IOException) = queue.put(e)
        fun eof() = queue.put(Eof)
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int = when (val next = queue.take()) {
            is ByteArray -> next.copyInto(b, off).let { next.size }
            is IOException -> throw next
            Eof -> -1
            else -> throw IOException("closed")
        }
        override fun close() = queue.put(Close)
    }

    private class Harness(bufferSize: Int = 4096) {
        val input = ScriptedInput()
        val counters = PacketCounters()
        val seen = AtomicInteger()
        val failures = AtomicInteger()
        val failed = CountDownLatch(1)
        val reader = TunReader(
            input, { _, _, _ -> seen.incrementAndGet() }, counters,
            { failures.incrementAndGet(); failed.countDown() }, bufferSize,
        )

        fun waitUntil(condition: () -> Boolean) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (!condition() && System.nanoTime() < deadline) Thread.sleep(5)
            assertTrue("condition not reached in time", condition())
        }
    }

    @Test
    fun countsValidAndInvalidPacketsAndPassesValidOnesToTheSink() {
        val h = Harness()
        h.reader.start()
        h.input.packet(TestPackets.ipv4(TestPackets.SRC, TestPackets.DST))
        h.input.packet(ByteArray(5) { 0x10 })
        h.input.packet(TestPackets.ipv6())
        h.waitUntil { h.counters.snapshot().let { it.validPackets + it.invalidPackets } == 3L }
        val c = h.counters.snapshot()
        assertEquals(2L, c.validPackets)
        assertEquals(1L, c.invalidPackets)
        assertEquals(1L, c.ipv4Packets)
        assertEquals(1L, c.ipv6Packets)
        assertEquals(28L + 48L, c.validBytes)
        assertEquals(2, h.seen.get())
        assertTrue(h.reader.stop())
        assertEquals(0, h.failures.get())
    }

    @Test
    fun stopUnblocksAReadInProgressWithoutReportingFailure() {
        val h = Harness()
        h.reader.start()
        Thread.sleep(50)
        assertTrue("reader thread must end", h.reader.stop())
        assertEquals(0, h.failures.get())
    }

    @Test
    fun ioErrorIsReportedOnce() {
        val h = Harness()
        h.reader.start()
        h.input.fail(IOException("boom"))
        assertTrue(h.failed.await(3, TimeUnit.SECONDS))
        assertTrue(h.reader.awaitStop())
        assertEquals(1, h.failures.get())
    }

    @Test
    fun unexpectedEndOfStreamIsAFailure() {
        val h = Harness()
        h.reader.start()
        h.input.eof()
        assertTrue(h.failed.await(3, TimeUnit.SECONDS))
        assertEquals(1, h.failures.get())
    }

    @Test
    fun sinkExceptionEndsTheReaderAsAFailure() {
        val input = ScriptedInput()
        val failed = CountDownLatch(1)
        val reader = TunReader(
            input, { _, _, _ -> error("sink broke") }, PacketCounters(), { failed.countDown() },
        )
        reader.start()
        input.packet(TestPackets.ipv4(TestPackets.SRC, TestPackets.DST))
        assertTrue(failed.await(3, TimeUnit.SECONDS))
        assertTrue(reader.awaitStop())
    }

    @Test
    fun oversizedPacketsAreCountedInvalidNotCrashed() {
        val h = Harness(bufferSize = 16)
        // Read length is capped by the buffer, so the header says more than was read.
        h.reader.start()
        h.input.packet(TestPackets.ipv4(TestPackets.SRC, TestPackets.DST, payload = 8).copyOf(16))
        h.waitUntil { h.counters.snapshot().invalidPackets == 1L }
        assertFalse(h.failed.await(100, TimeUnit.MILLISECONDS))
        h.reader.stop()
    }

    @Test
    fun stopBeforeStartIsSafeAndSecondStartIsRefused() {
        val h = Harness()
        assertTrue(h.reader.stop())
        val h2 = Harness()
        h2.reader.start()
        try {
            h2.reader.start()
            error("second start must fail")
        } catch (_: IllegalStateException) {
        } finally {
            h2.reader.stop()
        }
    }
}
