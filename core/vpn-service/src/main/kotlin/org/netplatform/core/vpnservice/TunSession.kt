package org.netplatform.core.vpnservice


import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean
import org.netplatform.core.tun.PacketCounters
import org.netplatform.core.tun.PacketSink
import org.netplatform.core.tun.TunReader

/** Owns the tunnel descriptor and its reader. [close] is idempotent and always releases both. */
internal class TunSession(
    private val descriptor: ParcelFileDescriptor,
    sink: PacketSink,
    onFailure: (Throwable) -> Unit,
) : AutoCloseable {
    val counters = PacketCounters()

    /** Writes to the tunnel. Shares the descriptor; closing it is [close]'s job, not the stream's. */
    val output: java.io.OutputStream = java.io.FileOutputStream(descriptor.fileDescriptor)
    private val reader = TunReader(FileInputStream(descriptor.fileDescriptor), sink, counters, onFailure)
    private val closed = AtomicBoolean(false)

    fun start() = reader.start()

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        reader.requestStop()
        // Closing the descriptor is what wakes a read that is blocked in the kernel.
        try {
            descriptor.close()
        } catch (_: java.io.IOException) {
            // Nothing more can be done; the reader still ends when its read fails.
        }
        reader.awaitStop()
    }
}
