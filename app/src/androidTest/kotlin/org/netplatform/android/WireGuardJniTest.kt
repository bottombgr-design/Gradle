package org.netplatform.android

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.net.DatagramSocket
import java.security.KeyPairGenerator
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.netplatform.engines.wireguard.BridgeError
import org.netplatform.engines.wireguard.BridgeResult
import org.netplatform.engines.wireguard.JniWireGuardBridge
import org.netplatform.engines.wireguard.NativeCallbacks

/**
 * Runs the real libnpengines.so through the real JNI layer on the device: two in-process tunnels
 * handshake and exchange a packet over loopback. No VPN consent is involved.
 */
@RunWith(AndroidJUnit4::class)
class WireGuardJniTest {
    private class Keys(val priv: ByteArray, val pub: ByteArray)

    private fun keys(): Keys {
        val pair = KeyPairGenerator.getInstance("X25519").generateKeyPair()
        return Keys(pair.private.encoded.takeLast(32).toByteArray(), pair.public.encoded.takeLast(32).toByteArray())
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun freePort() = DatagramSocket(0).use { it.localPort }

    private fun config(self: Keys, listen: Int, peer: Keys, peerPort: Int?, allowed: String) = buildString {
        appendLine("private_key=${hex(self.priv)}")
        appendLine("listen_port=$listen")
        appendLine("replace_peers=true")
        appendLine("public_key=${hex(peer.pub)}")
        peerPort?.let { appendLine("endpoint=127.0.0.1:$it") }
        appendLine("replace_allowed_ips=true")
        appendLine("allowed_ip=$allowed")
    }

    private fun ipv4(src: IntArray, dst: IntArray, payload: ByteArray): ByteArray {
        val p = ByteArray(20 + payload.size)
        p[0] = 0x45
        p[2] = (p.size shr 8).toByte()
        p[3] = p.size.toByte()
        p[8] = 64
        p[9] = 17
        src.forEachIndexed { i, v -> p[12 + i] = v.toByte() }
        dst.forEachIndexed { i, v -> p[16 + i] = v.toByte() }
        payload.copyInto(p, 20)
        return p
    }

    private class Callbacks(val allow: Boolean = true) : NativeCallbacks {
        val protectCalls = AtomicInteger()
        val logs = java.util.concurrent.CopyOnWriteArrayList<String>()
        override fun protect(fd: Int): Boolean { protectCalls.incrementAndGet(); return allow }
        override fun log(level: Int, message: String) { logs += message.take(200) }
    }

    @Test
    fun libraryLoadsAndReportsAVersion() {
        assertTrue("libnpengines.so did not load for this ABI", JniWireGuardBridge.isLoaded)
        assertEquals("np-engines-1", JniWireGuardBridge.nativeVersion)
    }

    @Test
    fun twoTunnelsExchangePacketsThroughJni() {
        assumeTrue("X25519 key generation needs API 33", Build.VERSION.SDK_INT >= 33)
        val a = keys()
        val b = keys()
        val pa = freePort()
        val pb = freePort()
        val ca = Callbacks()
        val cb = Callbacks()
        val ha = (JniWireGuardBridge.turnOn(config(a, pa, b, pb, "10.9.0.2/32"), 1420, ca) as BridgeResult.Started).handle
        val hb = (JniWireGuardBridge.turnOn(config(b, pb, a, null, "10.9.0.1/32"), 1420, cb) as BridgeResult.Started).handle
        try {
            assertTrue("sockets must be protected before use", ca.protectCalls.get() >= 1 && cb.protectCalls.get() >= 1)
            val packet = ipv4(intArrayOf(10, 9, 0, 1), intArrayOf(10, 9, 0, 2), "hello over jni".toByteArray())
            assertTrue(JniWireGuardBridge.writeToTunnel(ha, packet, packet.size))
            val buffer = ByteArray(2048)
            val n = JniWireGuardBridge.readFromTunnel(hb, buffer, 10_000)
            assertEquals(packet.size, n)
            assertArrayEquals(packet, buffer.copyOf(n))

            val stats = JniWireGuardBridge.statistics(ha)
            assertNotNull(stats)
            assertTrue(stats!!.contains("tx_bytes="))
            assertFalse(stats.contains("private_key"))
            assertFalse(stats.contains(hex(a.priv)))
        } finally {
            JniWireGuardBridge.turnOff(ha)
            JniWireGuardBridge.turnOff(hb)
        }
        assertEquals(-1, JniWireGuardBridge.readFromTunnel(ha, ByteArray(64), 10))
    }

    @Test
    fun aRefusedSocketFailsTheStart() {
        assumeTrue("X25519 key generation needs API 33", Build.VERSION.SDK_INT >= 33)
        val a = keys()
        val b = keys()
        val callbacks = Callbacks(allow = false)
        val result = JniWireGuardBridge.turnOn(config(a, freePort(), b, 51820, "10.9.0.2/32"), 1420, callbacks)
        result as BridgeResult.Failed
        assertEquals("detail=${result.detail} protectCalls=${callbacks.protectCalls.get()} logs=${callbacks.logs}", BridgeError.PROTECT_FAILED, result.error)
    }

    @Test
    fun aBadConfigurationIsRejectedWithoutQuotingIt() {
        val result = JniWireGuardBridge.turnOn("private_key=not-hex-secret\n", 1420, Callbacks())
        result as BridgeResult.Failed
        assertEquals(BridgeError.INVALID_CONFIGURATION, result.error)
        assertFalse(result.detail.contains("not-hex-secret"))
    }
}
