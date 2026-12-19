package org.netplatform.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.netplatform.engines.xray.JniXrayBridge
import org.netplatform.engines.xray.NativeXrayBridge
import org.netplatform.engines.xray.XrayCallbacks
import org.netplatform.engines.xray.XrayConfigBuilder
import org.netplatform.engines.xray.XrayLinkParser
import org.netplatform.engines.xray.XrayParseOutcome
import org.netplatform.engines.xray.XrayStartResult

/**
 * Phase 04 premise, measured on a device: Xray's TUN inbound, given one end of a datagram
 * socketpair instead of a TUN device, reads and answers IP packets that the app writes to the
 * other end. A local UDP echo server stands in for the internet; the engine's only outbound
 * redirects every connection to it.
 */
@RunWith(AndroidJUnit4::class)
class XrayJniTest {
    private val bridge = JniXrayBridge
    private var handle = 0
    private lateinit var echo: DatagramSocket
    private val echoed = AtomicInteger()
    private val protectCalls = AtomicInteger()
    @Volatile private var allowProtect = true

    private val callbacks = object : XrayCallbacks {
        override fun protect(fd: Int): Boolean {
            protectCalls.incrementAndGet()
            return allowProtect
        }
    }

    @Before
    fun setUp() {
        assumeTrue("libnpengines.so must load for this ABI", bridge.isLoaded)
        echo = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        Thread {
            val buf = ByteArray(2048)
            while (!echo.isClosed) {
                val p = DatagramPacket(buf, buf.size)
                try { echo.receive(p) } catch (_: Exception) { return@Thread }
                echoed.incrementAndGet()
                // The test may close the socket while a late datagram is being answered.
                try { echo.send(DatagramPacket(p.data, p.length, p.socketAddress)) } catch (_: Exception) { return@Thread }
            }
        }.apply { isDaemon = true }.start()
    }

    @After
    fun tearDown() {
        if (handle > 0) bridge.stop(handle)
        handle = 0
        if (::echo.isInitialized) echo.close()
    }

    private fun config(redirectPort: Int = echo.localPort) = """
        {"inbounds":[{"protocol":"tun","tag":"tun-in"}],
         "outbounds":[{"protocol":"freedom","settings":{"redirect":"127.0.0.1:$redirectPort"}}]}
    """.trimIndent()

    private fun start(cfg: String = config()): XrayStartResult = bridge.start(cfg, 1400, callbacks)

    private fun startOk(): Int {
        val result = start()
        assertTrue("start failed: $result", result is XrayStartResult.Started)
        return (result as XrayStartResult.Started).handle.also { handle = it }
    }

    /** Sends [text] as UDP to 10.0.0.9:7 and waits for the engine's answer from that address. */
    private fun exchange(text: String, seconds: Int = 15): TestPackets.Udp? {
        val out = TestPackets.udp("10.0.0.2", "10.0.0.9", 40000, 7, text.toByteArray())
        val buf = ByteArray(2048)
        val end = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < end) {
            bridge.send(handle, out, out.size)
            val waitUntil = System.currentTimeMillis() + 1000
            while (System.currentTimeMillis() < waitUntil) {
                val n = bridge.receive(handle, buf, 250)
                if (n < 0) return null
                val reply = if (n > 0) TestPackets.parseUdp(buf, n) else null
                if (reply != null && reply.srcIp == "10.0.0.9" && reply.srcPort == 7) return reply
            }
        }
        return null
    }

    @Test
    fun theEngineAnswersPacketsWrittenToItsSocketpair() {
        startOk()
        val reply = exchange("hello-xray")
        assertNotNull("no reply came back through the socketpair; stats=${bridge.statistics(handle)}", reply)
        assertEquals("10.0.0.2", reply!!.dstIp)
        assertEquals(40000, reply.dstPort)
        assertEquals("hello-xray", String(reply.payload))
        assertTrue("the outbound socket must have been offered to protect()", protectCalls.get() > 0)
        val stats = bridge.statistics(handle)!!
        assertFalse("packets must have flowed to the engine: $stats", stats.contains("to_engine_packets=0\n"))
        assertFalse("packets must have flowed from the engine: $stats", stats.contains("from_engine_packets=0\n"))
    }

    @Test
    fun aSocketThatCannotBeProtectedIsRefusedAndNothingEscapes() {
        allowProtect = false
        startOk()
        val reply = exchange("must-not-arrive", seconds = 6)
        assertEquals("no reply may come back when protect() refuses", null, reply)
        assertEquals("nothing may reach the server", 0, echoed.get())
        assertTrue("protect() must have been consulted", protectCalls.get() > 0)
        val stats = bridge.statistics(handle)
        assertNotNull("the engine itself must still be running", stats)
        assertFalse("the refused sockets must be counted: $stats", stats!!.contains("sockets_refused=0\n"))
    }

    @Test
    fun aConfigurationTheGuardRefusesIsRejectedWithoutQuotingValues() {
        val secret = "SECRET-IDENTITY-0123456789"
        val cfg = """{"inbounds":[{"protocol":"socks","port":1080}],
            "outbounds":[{"protocol":"vless","settings":{"id":"$secret"}}]}"""
        val result = start(cfg)
        assertTrue("must be refused: $result", result is XrayStartResult.Failed)
        result as XrayStartResult.Failed
        assertEquals(NativeXrayBridge.ERR_CONFIG, result.code)
        assertFalse("the message quotes a value: ${result.message}", result.message.contains(secret))
        assertTrue(result.message.isNotBlank())
    }

    @Test
    fun configurationsBuiltFromProfilesAreAcceptedByRealXray() {
        val id = "11111111-2222-3333-4444-555555555555"
        val key = "A".repeat(43)
        val links = listOf(
            "vless://$id@203.0.113.9:443?security=reality&sni=front.example.net&pbk=$key&sid=ab12&flow=xtls-rprx-vision",
            "vless://$id@203.0.113.9:443?security=tls&sni=example.org&alpn=h2",
            "vless://$id@203.0.113.9:443?type=ws&security=tls&sni=example.org&path=%2Fws&host=cdn.example.net",
            "vless://$id@[2001:db8::9]:443?security=tls&sni=example.org&fp=firefox",
        )
        for (link in links) {
            val profile = (XrayLinkParser.parse("p", "n", link) as XrayParseOutcome.Success).profile
            val result = bridge.start(XrayConfigBuilder.build(profile, 1400), 1400, callbacks)
            assertTrue("real Xray refused a built configuration for ${profile.security}/${profile.network}: $result", result is XrayStartResult.Started)
            bridge.stop((result as XrayStartResult.Started).handle)
        }
    }

    @Test
    fun onlyOneEngineRunsAndItCanBeStartedAgainAfterStopping() {
        startOk()
        val second = start()
        assertTrue("a second engine must be refused: $second", second is XrayStartResult.Failed)
        assertEquals(NativeXrayBridge.ERR_ALREADY_RUNNING, (second as XrayStartResult.Failed).code)

        bridge.stop(handle)
        assertEquals("a stopped engine reports closed", -1, bridge.receive(handle, ByteArray(64), 100))
        handle = 0

        startOk()
        val reply = exchange("after-restart")
        assertNotNull("the restarted engine must answer; stats=${bridge.statistics(handle)}", reply)
        assertEquals("after-restart", String(reply!!.payload))
    }
}
