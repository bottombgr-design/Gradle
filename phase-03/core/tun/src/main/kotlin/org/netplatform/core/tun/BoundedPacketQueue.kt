package org.netplatform.core.tun


import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Fixed-capacity queue. Backpressure policy: when full, the newest item is dropped and
 * counted, and the producer is never blocked. The queue never grows.
 */
class BoundedPacketQueue<T : Any>(val capacity: Int) {
    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    private val queue = ArrayBlockingQueue<T>(capacity)
    private val dropped = AtomicLong()

    fun offer(item: T): Boolean {
        val accepted = queue.offer(item)
        if (!accepted) dropped.incrementAndGet()
        return accepted
    }

    fun poll(timeoutMillis: Long): T? = queue.poll(timeoutMillis, TimeUnit.MILLISECONDS)

    val size: Int get() = queue.size
    val droppedCount: Long get() = dropped.get()

    fun clear() = queue.clear()
}
