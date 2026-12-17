package org.netplatform.core.engineapi

import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import org.netplatform.core.tun.PacketSink
import org.netplatform.core.tun.PacketWriter
import org.netplatform.core.tun.WriteResult

/** Totals for the two directions. A "dropped" packet was refused, never delivered somewhere else. */
data class PumpCounters(
    val uplinkPackets: Long,
    val uplinkDropped: Long,
    val downlinkPackets: Long,
    val downlinkDropped: Long,
)

/**
 * Moves packets between the system tunnel and one engine.
 *
 * Uplink: [uplink] is given to the tunnel reader and hands each packet to the engine without
 * blocking. If the engine refuses it, or the pump is stopped, the packet is dropped and counted.
 * It is never sent anywhere else, so an engine problem cannot make protected traffic leave
 * unprotected.
 *
 * Downlink: one thread takes packets from the engine and writes them to the tunnel. A packet
 * that is not a valid IP packet is dropped. [onFailure] runs at most once, on the downlink
 * thread, when the engine closes or the tunnel cannot be written, and never after [stop].
 */
class EnginePump(
    private val port: IpPacketPort,
    output: OutputStream,
    private val onFailure: (Throwable) -> Unit,
    private val bufferSize: Int = DEFAULT_BUFFER_SIZE,
    private val pollMillis: Long = POLL_MILLIS,
) {
    private val writer = PacketWriter(output)
    private val stopRequested = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val failed = AtomicBoolean(false)
    private val uplinkPackets = AtomicLong()
    private val uplinkDropped = AtomicLong()
    private val downlinkPackets = AtomicLong()
    private val downlinkDropped = AtomicLong()
    private val thread = Thread(::downlinkLoop, THREAD_NAME).apply { isDaemon = true }

    val uplink: PacketSink = PacketSink { _, buffer, length ->
        if (stopRequested.get() || !port.send(buffer, length)) {
            uplinkDropped.incrementAndGet()
        } else {
            uplinkPackets.incrementAndGet()
        }
    }

    fun counters() = PumpCounters(
        uplinkPackets.get(), uplinkDropped.get(), downlinkPackets.get(), downlinkDropped.get(),
    )

    fun start() {
        check(started.compareAndSet(false, true)) { "Pump already started" }
        thread.start()
    }

    /** Idempotent. Waits briefly for the downlink thread; returns false if it is still running. */
    fun stop(timeoutMillis: Long = STOP_TIMEOUT_MILLIS): Boolean {
        stopRequested.set(true)
        if (!started.get() || Thread.currentThread() === thread) return true
        try {
            thread.join(timeoutMillis)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return !thread.isAlive
    }

    private fun downlinkLoop() {
        val buffer = ByteArray(bufferSize)
        try {
            while (!stopRequested.get()) {
                when (val n = port.receive(buffer, pollMillis)) {
                    0 -> Unit
                    -1 -> {
                        fail(IOException("The engine closed"))
                        return
                    }
                    in 1..bufferSize -> when (val r = writer.write(buffer, n)) {
                        WriteResult.Written -> downlinkPackets.incrementAndGet()
                        is WriteResult.Rejected -> downlinkDropped.incrementAndGet()
                        is WriteResult.Failed -> {
                            fail(r.error)
                            return
                        }
                    }
                    else -> downlinkDropped.incrementAndGet() // did not fit, or an unknown code
                }
            }
        } catch (e: RuntimeException) {
            fail(e)
        }
    }

    private fun fail(error: Throwable) {
        if (!stopRequested.get() && failed.compareAndSet(false, true)) onFailure(error)
    }

    companion object {
        const val THREAD_NAME = "engine-downlink"
        const val DEFAULT_BUFFER_SIZE = 32 * 1024
        const val POLL_MILLIS = 250L
        const val STOP_TIMEOUT_MILLIS = 2_000L
    }
}
