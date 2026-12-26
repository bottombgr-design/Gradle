package org.netplatform.android

import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.security.KeyPairGenerator
import java.util.Base64
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.netplatform.android.engine.LateBoundTunnelServices
import org.netplatform.android.engine.WireGuardPlanResult
import org.netplatform.android.engine.WireGuardTunnelPlan
import org.netplatform.core.common.VpnFailure
import org.netplatform.core.common.VpnState
import org.netplatform.core.engineapi.EngineLog
import org.netplatform.core.monitoring.FlowMonitor
import org.netplatform.core.monitoring.InMemoryRecordStore
import org.netplatform.core.vpnservice.EngineTunnelRegistry
import org.netplatform.core.vpnservice.MonitorRuntime
import org.netplatform.core.vpnservice.SingleLanePolicy
import org.netplatform.core.vpnservice.VpnLauncher
import org.netplatform.core.vpnservice.VpnRuntime
import org.netplatform.engines.wireguard.BridgeResult
import org.netplatform.engines.wireguard.JniWireGuardBridge
import org.netplatform.engines.wireguard.NativeCallbacks
import org.netplatform.engines.wireguard.ParseOutcome
import org.netplatform.engines.wireguard.WireGuardConfigParser
import org.netplatform.engines.wireguard.WireGuardEngine
import org.netplatform.engines.wireguard.WireGuardNativeBackend
import org.netplatform.engines.wireguard.WireGuardProfile

/**
 * Phase 03 acceptance against a controlled test server, on a device: the real VpnService runs a
 * real WireGuard engine, and a second WireGuard instance in this process plays the server.
 * Traffic from an ordinary UDP socket crosses the system tunnel, the engine and the network
 * stack to the server, and the server's reply comes back the same way.
 */
@RunWith(AndroidJUnit4::class)
class WireGuardTunnelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val late = LateBoundTunnelServices()
    private val log = EngineLog()
    private val backend = WireGuardNativeBackend(JniWireGuardBridge, late, late, log)

    private class Keys(val priv: ByteArray, val pub: ByteArray)

    private fun keys(): Keys {
        val pair = KeyPairGenerator.getInstance("X25519").generateKeyPair()
        return Keys(pair.private.encoded.takeLast(32).toByteArray(), pair.public.encoded.takeLast(32).toByteArray())
    }

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun freePort() = DatagramSocket(0).use { it.localPort }

    /** The controlled server: a second tunnel on loopback that owns 10.9.0.2. */
    private inner class Server(private val clientPub: ByteArray) {
        val keys = keys()
        val port = freePort()
        var handle = 0

        fun start() {
            val uapi = "private_key=${hex(keys.priv)}\nlisten_port=$port\nreplace_peers=true\n" +
                "public_key=${hex(clientPub)}\nreplace_allowed_ips=true\nallowed_ip=10.9.0.1/32\n"
            val callbacks = object : NativeCallbacks {
                override fun protect(fd: Int) = true
                override fun log(level: Int, message: String) = Unit
            }
            handle = (JniWireGuardBridge.turnOn(uapi, 1420, callbacks) as BridgeResult.Started).handle
        }

        fun stop() {
            if (handle != 0) JniWireGuardBridge.turnOff(handle)
            handle = 0
        }

        /** Waits up to [timeoutMillis] for one packet; null if none arrived. */
        fun receiveOrNull(timeoutMillis: Long): ByteArray? {
            val buffer = ByteArray(2048)
            val n = JniWireGuardBridge.readFromTunnel(handle, buffer, timeoutMillis)
            return if (n > 0) buffer.copyOf(n) else null
        }

        fun send(packet: ByteArray) = assertTrue(JniWireGuardBridge.writeToTunnel(handle, packet, packet.size))
    }

    @Volatile private var lastCounters: Any? = null
    private val watcher = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default + kotlinx.coroutines.SupervisorJob())

    private fun diagnostics(): String =
        "tunnel counters=$lastCounters; engine stats=${backend.statistics()}; engine log: ${log.exportText()}"

    private lateinit var clientKeys: Keys
    private var server: Server? = null

    @Before
    fun setUp() {
        assumeTrue("X25519 key generation needs API 33", Build.VERSION.SDK_INT >= 33)
        assumeTrue("libnpengines.so must load", JniWireGuardBridge.isLoaded)
        grantVpnConsent()
        VpnLauncher.stop(context)
        waitFor(VpnState.STOPPED)
        clientKeys = keys()
        server = Server(clientKeys.pub).also { it.start() }
    }

    @After
    fun tearDown() {
        VpnLauncher.stop(context)
        runCatching { waitFor(VpnState.STOPPED) }
        watcher.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        server?.stop()
    }

    private fun grantVpnConsent() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        // Read the output to the end: closing the stream early returns before the command has run.
        ParcelFileDescriptor.AutoCloseInputStream(
            automation.executeShellCommand("appops set ${context.packageName} ACTIVATE_VPN allow"),
        ).use { it.readBytes() }
        assumeTrue("VPN consent could not be granted from the shell", VpnLauncher.prepareIntent(context) == null)
    }

    private fun profile(endpoint: String, allowed: String = "10.9.0.2/32"): WireGuardProfile {
        val s = server!!
        val text = """
            [Interface]
            PrivateKey = ${b64(clientKeys.priv)}
            Address = 10.9.0.1/32

            [Peer]
            PublicKey = ${b64(s.keys.pub)}
            Endpoint = $endpoint
            AllowedIPs = $allowed
        """.trimIndent()
        val outcome = WireGuardConfigParser.parse("test-profile", "Test", text)
        return (outcome as? ParseOutcome.Success)?.profile
            ?: error("test profile rejected: ${(outcome as ParseOutcome.Failure).issues}")
    }

    private fun connect(profile: WireGuardProfile) {
        val result = WireGuardTunnelPlan.create(profile, backend, late) { WireGuardEngine(backend) }
        val plan = (result as WireGuardPlanResult.Ready).plan
        watcher.launch { VpnRuntime.counters.collect { lastCounters = it } }
        EngineTunnelRegistry.submit(plan)
        VpnLauncher.start(context)
    }

    private fun waitFor(state: VpnState, timeoutMillis: Long = 30_000) {
        val end = System.currentTimeMillis() + timeoutMillis
        while (VpnRuntime.status.value.state != state && System.currentTimeMillis() < end) Thread.sleep(50)
        val status = VpnRuntime.status.value
        assertEquals("waiting for $state, status is $status; engine log: ${log.exportText()}", state, status.state)
    }

    private fun checksum(b: ByteArray, len: Int): Int {
        var sum = 0
        var i = 0
        while (i + 1 < len) { sum += ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF); i += 2 }
        while (sum ushr 16 != 0) sum = (sum and 0xFFFF) + (sum ushr 16)
        return sum.inv() and 0xFFFF
    }

    /** IPv4 + UDP (checksum 0, which IPv4 allows) from the server's address to the client. */
    private fun udpReply(srcPort: Int, dstPort: Int, payload: ByteArray): ByteArray {
        val p = ByteArray(28 + payload.size)
        p[0] = 0x45
        p[2] = (p.size shr 8).toByte(); p[3] = p.size.toByte()
        p[8] = 64; p[9] = 17
        intArrayOf(10, 9, 0, 2).forEachIndexed { i, v -> p[12 + i] = v.toByte() }
        intArrayOf(10, 9, 0, 1).forEachIndexed { i, v -> p[16 + i] = v.toByte() }
        val c = checksum(p, 20)
        p[10] = (c shr 8).toByte(); p[11] = c.toByte()
        p[20] = (srcPort shr 8).toByte(); p[21] = srcPort.toByte()
        p[22] = (dstPort shr 8).toByte(); p[23] = dstPort.toByte()
        val udpLen = 8 + payload.size
        p[24] = (udpLen shr 8).toByte(); p[25] = udpLen.toByte()
        payload.copyInto(p, 28)
        return p
    }

    /**
     * Sends [text] to the server address through the system until the server sees it, then answers
     * and returns what the client received. Android applies a new VPN's routes to the app a moment
     * after the service reports RUNNING, and WireGuard drops packets queued during the handshake,
     * so a real client retries too.
     */
    private fun roundTrip(socket: DatagramSocket, text: String): ByteArray {
        val out = text.toByteArray()
        var seen: ByteArray? = null
        for (attempt in 1..25) {
            socket.send(DatagramPacket(out, out.size, InetAddress.getByName("10.9.0.2"), 9))
            val deadline = System.currentTimeMillis() + 1_000
            while (seen == null && System.currentTimeMillis() < deadline) {
                val p = server!!.receiveOrNull(deadline - System.currentTimeMillis()) ?: break
                if (p.size > 28 && p[9].toInt() == 17 && String(p, 28, p.size - 28) == text) seen = p
            }
            if (seen != null) break
        }
        assertNotNull("the server received nothing through the tunnel; ${diagnostics()}", seen)
        val packet = seen!!
        val clientPort = ((packet[20].toInt() and 0xFF) shl 8) or (packet[21].toInt() and 0xFF)
        server!!.send(udpReply(9, clientPort, "re:$text".toByteArray()))
        val buf = ByteArray(512)
        val reply = DatagramPacket(buf, buf.size)
        socket.soTimeout = 20_000
        try {
            socket.receive(reply)
        } catch (e: SocketTimeoutException) {
            error("the reply never came back through the tunnel; ${diagnostics()}")
        }
        assertEquals("10.9.0.2", reply.address.hostAddress)
        return reply.data.copyOf(reply.length)
    }

    @Test
    fun trafficFlowsBothWaysAndStatisticsAreReported() {
        connect(profile("127.0.0.1:${server!!.port}"))
        waitFor(VpnState.RUNNING)
        DatagramSocket().use { socket ->
            assertEquals("re:hello", String(roundTrip(socket, "hello")))
            assertEquals("re:second", String(roundTrip(socket, "second")))
        }
        val stats = backend.statistics()
        assertNotNull("statistics must be reported while connected", stats)
        assertTrue("sent bytes ${stats!!.sentBytes}", (stats.sentBytes ?: 0L) > 0L)
        assertTrue("received bytes ${stats.receivedBytes}", (stats.receivedBytes ?: 0L) > 0L)
        assertTrue("a handshake must be recorded", (stats.lastHandshakeAtMillis ?: 0L) > 0L)
        assertEquals(null, VpnRuntime.status.value.failure)
        assertTrue("the log must not contain the private key", !log.exportText().contains(b64(clientKeys.priv)))
    }

    @Test
    fun aSingleEngineTunnelIsMonitoredWhenMonitoringIsOnAndStillForwards() {
        val monitor = FlowMonitor(InMemoryRecordStore()).also { it.setEnabled(true) }
        val previous = MonitorRuntime.monitor
        MonitorRuntime.monitor = monitor
        try {
            connect(profile("127.0.0.1:${server!!.port}"))
            waitFor(VpnState.RUNNING)
            DatagramSocket().use { assertEquals("re:seen", String(roundTrip(it, "seen"))) }
            // The reply reaches the app a moment before the monitor is told about it.
            val deadline = System.currentTimeMillis() + 5_000
            while (monitor.liveFlows().none { it.bytesDown > 0 } && System.currentTimeMillis() < deadline) Thread.sleep(25)
            val flows = monitor.liveFlows()
            assertTrue(
                "a flow on the engine with traffic both ways; flows=$flows",
                flows.any { it.engineId == SingleLanePolicy.LANE_ID && it.bytesUp > 0 && it.bytesDown > 0 },
            )
            assertEquals(null, VpnRuntime.status.value.failure)
        } finally {
            MonitorRuntime.monitor = previous
        }
    }

    @Test
    fun disconnectStopsTheEngineAndReconnectingWorks() {
        connect(profile("127.0.0.1:${server!!.port}"))
        waitFor(VpnState.RUNNING)
        DatagramSocket().use { assertEquals("re:one", String(roundTrip(it, "one"))) }

        VpnLauncher.stop(context)
        waitFor(VpnState.STOPPED)
        val end = System.currentTimeMillis() + 10_000
        while (backend.packetPort != null && System.currentTimeMillis() < end) Thread.sleep(50)
        assertNull("the engine must be stopped after disconnect", backend.packetPort)
        assertNull(backend.statistics())

        // Recovery: connect again with a fresh plan against the same server.
        connect(profile("127.0.0.1:${server!!.port}"))
        waitFor(VpnState.RUNNING)
        DatagramSocket().use { assertEquals("re:two", String(roundTrip(it, "two"))) }
    }

    @Test
    fun anEngineThatStopsUnderTheTunnelFailsTheTunnelInsteadOfLeaking() {
        connect(profile("127.0.0.1:${server!!.port}"))
        waitFor(VpnState.RUNNING)
        kotlinx.coroutines.runBlocking { backend.stop() }
        waitFor(VpnState.FAILED)
        assertEquals(VpnFailure.ENGINE_STOPPED_UNEXPECTEDLY, VpnRuntime.status.value.failure)
    }

    @Test
    fun anEngineThatCannotStartFailsTheTunnelAndLeavesNothingRunning() {
        // A name that cannot be resolved: the engine refuses to start before opening anything.
        connect(profile("no-such-host.invalid:51820"))
        waitFor(VpnState.FAILED)
        assertEquals(VpnFailure.ENGINE_START_FAILED, VpnRuntime.status.value.failure)
        assertNull(backend.packetPort)
    }

    @Test
    fun aFullTunnelProfileIsRefusedBeforeAnythingStarts() {
        val result = WireGuardTunnelPlan.create(profile("127.0.0.1:1", allowed = "0.0.0.0/0"), backend, late) { WireGuardEngine(backend) }
        val rejected = result as WireGuardPlanResult.Rejected
        assertTrue(rejected.reason.contains("kill switch"))
        assertEquals(VpnState.STOPPED, VpnRuntime.status.value.state)
    }
}
