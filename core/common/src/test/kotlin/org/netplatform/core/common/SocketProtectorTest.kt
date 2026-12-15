package org.netplatform.core.common


import java.net.DatagramSocket
import java.net.Socket
import org.junit.Assert.assertThrows
import org.junit.Test

class SocketProtectorTest {
    private class Fake(private val result: Boolean) : SocketProtector {
        override fun protect(socket: Socket) = result
        override fun protect(socket: DatagramSocket) = result
    }

    @Test
    fun successfulProtectionDoesNotThrow() {
        Socket().use { Fake(true).protectOrThrow(it) }
        DatagramSocket(null).use { Fake(true).protectOrThrow(it) }
    }

    @Test
    fun failedProtectionThrows() {
        Socket().use { assertThrows(SocketProtectionException::class.java) { Fake(false).protectOrThrow(it) } }
        DatagramSocket(null).use {
            assertThrows(SocketProtectionException::class.java) { Fake(false).protectOrThrow(it) }
        }
    }
}
