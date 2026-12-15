package org.netplatform.core.tun


import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Receives each valid packet. [buffer] is reused after the call returns, so copy what you
 * keep. An exception thrown here ends the reader and is reported as a failure.
 */
fun interface PacketSink {
    fun onPacket(info: PacketInfo, buffer: ByteArray, length: Int)
}

/**
 * Reads packets from the tunnel on one thread. [onFailure] runs at most once, on the reader
 * thread, and never after [stop] was requested.
 */
class TunReader(
    private val input: InputStream,
    private val sink: PacketSink,
    private val counters: PacketCounters,
    private val onFailure: (Throwable) -> Unit,
    bufferSize: Int = DEFAULT_BUFFER_SIZE,
    threadName: String = THREAD_NAME,
) {
    private val buffer = ByteArray(bufferSize)
    private val stopRequested = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val thread = Thread(::run, threadName).apply { isDaemon = true }

    fun start() {
        check(started.compareAndSet(false, true)) { "Reader already started" }
        thread.start()
    }

    /** Marks the reader as stopping and closes the stream. Does not wait. */
    fun requestStop() {
        stopRequested.set(true)
        try {
            input.close()
        } catch (_: IOException) {
            // Already closed or broken; the read loop is ending either way.
        }
    }

    /** Waits for the reader thread to end. Returns false if it is still running. */
    fun awaitStop(timeoutMillis: Long = STOP_TIMEOUT_MILLIS): Boolean {
        if (!started.get() || Thread.currentThread() === thread) return true
        try {
            thread.join(timeoutMillis)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return !thread.isAlive
    }

    fun stop(timeoutMillis: Long = STOP_TIMEOUT_MILLIS): Boolean {
        requestStop()
        return awaitStop(timeoutMillis)
    }

    private fun run() {
        var emptyReads = 0
        try {
            while (!stopRequested.get()) {
                val n = input.read(buffer)
                when {
                    n < 0 -> throw IOException("Tunnel stream ended")
                    n == 0 -> {
                        // A blocking tunnel never returns 0. Refuse to spin if one does.
                        if (++emptyReads >= MAX_EMPTY_READS) throw IOException("Tunnel returned repeated empty reads")
                    }
                    else -> {
                        emptyReads = 0
                        handle(n)
                    }
                }
            }
        } catch (e: IOException) {
            fail(e)
        } catch (e: RuntimeException) {
            fail(e)
        }
    }

    private fun handle(length: Int) {
        when (val result = PacketParser.parse(buffer, length)) {
            is ParseResult.Valid -> {
                counters.recordValid(result.info)
                sink.onPacket(result.info, buffer, length)
            }
            is ParseResult.Invalid -> counters.recordInvalid()
        }
    }

    private fun fail(error: Throwable) {
        if (!stopRequested.get()) onFailure(error)
    }

    companion object {
        const val THREAD_NAME = "tun-reader"
        const val DEFAULT_BUFFER_SIZE = 32 * 1024
        const val STOP_TIMEOUT_MILLIS = 2_000L
        private const val MAX_EMPTY_READS = 1_000
    }
}
