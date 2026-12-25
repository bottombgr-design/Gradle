package org.netplatform.android

import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.security.KeyPairGenerator
import java.util.Base64
import kotlinx.coroutines.runBlocking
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
import org.netplatform.android.engine.XrayPlanResult
import org.netplatform.android.engine.XrayTunnelPlan
import org.netplatform.core.common.IpPrefix
import org.netplatform.core.common.VpnFailure
import org.netplatform.core.common.VpnState
import org.netplatform.core.engineapi.EngineLog
import org.netplatform.core.engineapi.dispatch.AppRule
import org.netplatform.core.vpnservice.AndroidFlowOwnerResolver
import org.netplatform.core.monitoring.Attribution
import org.netplatform.core.monitoring.FlowMonitor
import org.netplatform.core.monitoring.InMemoryRecordStore
import org.netplatform.core.vpnservice.MonitorRuntime
import org.netplatform.core.vpnservice.DispatchingPlanResult
import org.netplatform.core.vpnservice.DispatchingTunnelPlan
import org.netplatform.core.vpnservice.EngineTunnelRegistry
import org.netplatform.core.vpnservice.LanePlan
import org.netplatform.core.vpnservice.VpnLauncher
import org.netplatform.core.vpnservice.VpnRuntime
import org.netplatform.engines.wireguard.BridgeResult
import org.netplatform.engines.wireguard.JniWireGuardBridge
import org.netplatform.engines.wireguard.NativeCallbacks
import org.netplatform.engines.wireguard.ParseOutcome
import org.netplatform.engines.wireguard.WireGuardConfigParser
import org.netplatform.engines.wireguard.WireGuardEngine
import org.netplatform.engines.wireguard.WireGuardNativeBackend
import org.netplatform.engines.xray.JniXrayBridge
import org.netplatform.engines.xray.XrayEngine
import org.netplatform.engines.xray.XrayLinkParser
import org.netplatform.engines.xray.XrayNativeBackend
import org.netplatform.engines.xray.XrayParseOutcome

/**
 * Phase 05 acceptance on a device: WireGuard and Xray run at the same time behind one VpnService
 * and one dispatcher. A second WireGuard instance in this process is the WireGuard server. Xray
 * has no server here (its server address accepts nothing), so for Xray these tests show that the
 * right packets reach it and that it can fail alone; they do not show proxying.
 */
@RunWith(AndroidJUnit4::class)
class MultiEngineTunnelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val late = LateBoundTunnelServices()
    private val wgLog = EngineLog()
    private val xrayLog = EngineLog()
    private val wgBackend = WireGuardNativeBackend(JniWireGuardBridge, late, late, wgLog)
    private val xrayBackend = XrayNativeBackend(JniXrayBridge, late, late, xrayLog)

    private class Keys(val priv: ByteArray, val pub: ByteArray)

    private fun keys(): Keys {
        val pair = KeyPairGenerator.getInstance("X25519").generateKeyPair()
        return Keys(pair.private.encoded.takeLast(32).toByteArray(), pair.public.encoded.takeLast(32).toByteArray())
    }

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private lateinit var clientKeys: Keys
    private lateinit var serverKeys: Keys
    private var serverPort = 0
    private var serverHandle = 0

    @Before
    fun setUp() {
        assumeTrue("X25519 key generation needs API 33", Build.VERSION.SDK_INT >= 33)
        assumeTrue("libnpengines.so must load", JniWireGuardBridge.isLoaded && JniXrayBridge.isLoaded)
        shell("appops set ${context.packageName} ACTIVATE_VPN allow")
        assumeTrue("VPN consent could not be granted from the shell", VpnLauncher.prepareIntent(context) == null)
        VpnLauncher.stop(context)
        waitFor(VpnState.STOPPED)
        clientKeys = keys()
        serverKeys = keys()
        serverPort = DatagramSocket(0).use { it.localPort }
        val uapi = "private_key=${hex(serverKeys.priv)}\nlisten_port=$serverPort\nreplace_peers=true\n" +
            "public_key=${hex(clientKeys.pub)}\nreplace_allowed_ips=true\nallowed_ip=10.9.0.1/32\n"
        val callbacks = object : NativeCallbacks {
            override fun protect(fd: Int) = true
            override fun log(level: Int, message: String) = Unit
        }
        serverHandle = (JniWireGuardBridge.turnOn(uapi, 1420, callbacks) as BridgeResult.Started).handle
    }

    @After
    fun tearDown() {
        VpnLauncher.stop(context)
        runCatching { waitFor(VpnState.STOPPED) }
        if (serverHandle != 0) JniWireGuardBridge.turnOff(serverHandle)
    }

    private fun shell(command: String): String {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        return ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { String(it.readBytes()) }
    }

    /**
     * Sends one datagram as the shell app (uid 2000). The text goes to nc through its standard
     * input: executeShellCommand has no shell, so a pipe in the command would not work.
     */
    private fun sendFromShell(host: String, port: Int, text: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val fds = automation.executeShellCommandRw("nc -u -w 1 $host $port")
        ParcelFileDescriptor.AutoCloseOutputStream(fds[1]).use { it.write("$text\n".toByteArray()) }
        // Do not wait for nc to exit: a UDP nc may keep waiting for an answer. It stops by itself
        // after its -w timeout, and nothing here needs its output.
        fds[0].close()
    }

    private fun waitFor(state: VpnState, timeoutMillis: Long = 30_000) {
        val end = System.currentTimeMillis() + timeoutMillis
        while (VpnRuntime.status.value.state != state && System.currentTimeMillis() < end) Thread.sleep(50)
        val status = VpnRuntime.status.value
        assertEquals("waiting for $state, status is $status; wg log: ${wgLog.exportText()}; xray log: ${xrayLog.exportText()}", state, status.state)
    }

    private fun waitUntil(what: String, timeoutMillis: Long = 15_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMillis
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(50)
        assertTrue("timed out waiting for $what", cond())
    }

    private fun wgProfile() = WireGuardConfigParser.parse(
        "wg-profile", "WG",
        """
        [Interface]
        PrivateKey = ${b64(clientKeys.priv)}
        Address = 10.9.0.1/32

        [Peer]
        PublicKey = ${b64(serverKeys.pub)}
        Endpoint = 127.0.0.1:$serverPort
        AllowedIPs = 10.9.0.2/32
        """.trimIndent(),
    ).let { (it as ParseOutcome.Success).profile }

    private fun xrayProfile(): org.netplatform.engines.xray.XrayProfile {
        val port = DatagramSocket(0).use { it.localPort } // nothing listens on it
        val link = "vless://11111111-2222-3333-4444-555555555555@127.0.0.1:$port?security=tls&sni=example.org"
        return (XrayLinkParser.parse("xray-profile", "Xray", link) as XrayParseOutcome.Success).profile
    }

    private fun connect(appRules: List<AppRule> = emptyList()) {
        val wg = (WireGuardTunnelPlan.create(wgProfile(), wgBackend, late) { WireGuardEngine(wgBackend) } as WireGuardPlanResult.Ready).plan
        val xray = (XrayTunnelPlan.create(xrayProfile(), listOf(IpPrefix("198.18.5.0", 24)), xrayBackend, late) {
            XrayEngine(xrayBackend, XrayTunnelPlan.DEFAULT_MTU)
        } as XrayPlanResult.Ready).plan
        val combined = DispatchingTunnelPlan.create(
            listOf(LanePlan("wireguard", wg), LanePlan("xray", xray)),
            appRules,
            AndroidFlowOwnerResolver(context),
        )
        EngineTunnelRegistry.submit((combined as DispatchingPlanResult.Ready).plan)
        VpnLauncher.start(context)
    }

    // ---- packets for the WireGuard server, as in WireGuardTunnelTest ----

    private fun serverReceive(timeoutMillis: Long): ByteArray? {
        val buffer = ByteArray(2048)
        val n = JniWireGuardBridge.readFromTunnel(serverHandle, buffer, timeoutMillis)
        return if (n > 0) buffer.copyOf(n) else null
    }

    /** Sends [text] to 10.9.0.2 until the WireGuard server sees it, answers, and returns the client's copy. */
    private fun wireGuardRoundTrip(socket: DatagramSocket, text: String): String {
        val out = text.toByteArray()
        var seen: ByteArray? = null
        for (attempt in 1..25) {
            socket.send(DatagramPacket(out, out.size, InetAddress.getByName("10.9.0.2"), 9))
            val deadline = System.currentTimeMillis() + 1_000
            while (seen == null && System.currentTimeMillis() < deadline) {
                val p = serverReceive(deadline - System.currentTimeMillis()) ?: break
                if (p.size > 28 && p[9].toInt() == 17 && String(p, 28, p.size - 28) == text) seen = p
            }
            if (seen != null) break
        }
        assertNotNull("the WireGuard server received nothing; wg stats=${wgBackend.statistics()}", seen)
        val clientPort = ((seen!![20].toInt() and 0xFF) shl 8) or (seen[21].toInt() and 0xFF)
        val reply = TestPackets.udp("10.9.0.2", "10.9.0.1", 9, clientPort, "re:$text".toByteArray())
        assertTrue(JniWireGuardBridge.writeToTunnel(serverHandle, reply, reply.size))
        val buf = ByteArray(512)
        val datagram = DatagramPacket(buf, buf.size)
        socket.soTimeout = 20_000
        try {
            socket.receive(datagram)
        } catch (e: SocketTimeoutException) {
            error("the reply never came back; wg stats=${wgBackend.statistics()}")
        }
        return String(datagram.data, 0, datagram.length)
    }

    private fun xraySent() = xrayBackend.statistics()?.sentBytes ?: 0L

    private fun sendToXrayRange(socket: DatagramSocket) {
        val data = "probe".toByteArray()
        socket.send(DatagramPacket(data, data.size, InetAddress.getByName("198.18.5.5"), 9))
    }

    @Test
    fun wireGuardAndXrayRunAtTheSameTimeAndEachGetsItsOwnTraffic() {
        connect()
        waitFor(VpnState.RUNNING)
        DatagramSocket().use { socket ->
            assertEquals("re:hello", wireGuardRoundTrip(socket, "hello"))
            val before = xraySent()
            for (attempt in 1..40) {
                sendToXrayRange(socket)
                Thread.sleep(250)
                if (xraySent() > before) break
            }
            assertTrue("Xray never saw its traffic; stats=${xrayBackend.statistics()}", xraySent() > before)
        }
        assertEquals(emptySet<String>(), VpnRuntime.failedEngines.value)
        assertNull(VpnRuntime.status.value.failure)
        val wgStats = wgBackend.statistics()!!
        assertTrue((wgStats.sentBytes ?: 0L) > 0L && (wgStats.receivedBytes ?: 0L) > 0L)
    }

    @Test
    fun oneEngineFailingDoesNotStopTheOtherAndTheLastFailureEndsTheTunnel() {
        connect()
        waitFor(VpnState.RUNNING)
        DatagramSocket().use { assertEquals("re:one", wireGuardRoundTrip(it, "one")) }

        runBlocking { xrayBackend.stop() }
        waitUntil("Xray to be reported as failed") { "xray" in VpnRuntime.failedEngines.value }
        assertEquals(VpnState.RUNNING, VpnRuntime.status.value.state)
        assertEquals(setOf("xray"), VpnRuntime.failedEngines.value)
        DatagramSocket().use { assertEquals("re:two", wireGuardRoundTrip(it, "two")) }

        runBlocking { wgBackend.stop() }
        waitFor(VpnState.FAILED)
        assertEquals(VpnFailure.ENGINE_STOPPED_UNEXPECTEDLY, VpnRuntime.status.value.failure)
    }

    @Test(timeout = 240_000)
    fun separateAppsUseSeparateEngines() {
        assumeTrue("nc is needed to send from another app", shell("which nc").trim().isNotEmpty())
        assumeTrue("executeShellCommandRw needs API 30", Build.VERSION.SDK_INT >= 30)
        val shellUid = 2000
        // Same destination for both apps. The app rule, not the address, decides.
        connect(listOf(AppRule(Process.myUid(), "wireguard"), AppRule(shellUid, "xray")))
        waitFor(VpnState.RUNNING)

        // The shell app's datagram to the WireGuard address goes to Xray, not to the WireGuard server.
        val before = xraySent()
        for (attempt in 1..30) {
            sendFromShell("10.9.0.2", 9, "shellprobe")
            Thread.sleep(250)
            if (xraySent() > before) break
        }
        assertTrue("the shell app's traffic did not reach Xray; stats=${xrayBackend.statistics()}", xraySent() > before)
        val stray = serverReceive(1_000)
        assertNull(
            "the WireGuard server must not see the shell app's traffic; got ${stray?.size} bytes: " +
                stray?.let { String(it, Charsets.ISO_8859_1).filter { c -> c.code in 32..126 } },
            stray,
        )

        // This app's datagram to the same address goes through WireGuard. A connected socket
        // lets the system find which app owns the flow.
        DatagramSocket().use { socket ->
            socket.connect(InetAddress.getByName("10.9.0.2"), 9)
            val text = "mine"
            val out = text.toByteArray()
            var seen = false
            for (attempt in 1..25) {
                socket.send(DatagramPacket(out, out.size))
                val p = serverReceive(1_000)
                if (p != null && p.size > 28 && String(p, 28, p.size - 28) == text) {
                    seen = true
                    break
                }
            }
            assertTrue("this app's traffic did not reach the WireGuard server", seen)
        }
        assertEquals(emptySet<String>(), VpnRuntime.failedEngines.value)
    }

    @Test(timeout = 120_000)
    fun monitorSeesWhichAppUsedWhichEngineWithoutChangingForwarding() {
        val store = InMemoryRecordStore()
        val monitor = FlowMonitor(store).also { it.setEnabled(true) }
        val previous = MonitorRuntime.monitor
        MonitorRuntime.monitor = monitor
        try {
            connect()
            waitFor(VpnState.RUNNING)
            // A connected socket lets the system name the app that owns the flow.
            DatagramSocket().use { socket ->
                socket.connect(InetAddress.getByName("10.9.0.2"), 9)
                val out = "monitored".toByteArray()
                var seen = false
                val got = mutableListOf<String>()
                for (attempt in 1..25) {
                    socket.send(DatagramPacket(out, out.size))
                    val p = serverReceive(1_000)
                    if (p != null) got += "${p.size}b proto=${p[9]} ${p.copyOfRange(12, 16).joinToString(".") { (it.toInt() and 0xFF).toString() }}"
                    if (p != null && p.size > 28 && String(p, 28, p.size - 28) == "monitored") { seen = true; break }
                }
                assertTrue("forwarding must still work while monitored; server got=$got; wg stats=${wgBackend.statistics()}; monitor=${monitor.stats()} live=${monitor.liveFlows()}; status=${VpnRuntime.status.value}; wg log: ${wgLog.exportText()}", seen)
            }
            waitUntil("the flow to be observed") { monitor.liveFlows().any { it.destination == "10.9.0.2" } }
            val live = monitor.liveFlows().first { it.destination == "10.9.0.2" }
            assertEquals(Process.myUid(), live.uid)
            assertEquals(Attribution.CONFIRMED, live.attribution)
            assertEquals("wireguard", live.engineId)
            assertTrue(live.bytesUp > 0)
            monitor.flush()
            val record = store.flows(10).first { it.destination == "10.9.0.2" }
            assertEquals(9, record.destinationPort)
            assertEquals(17, record.protocol)
        } finally {
            MonitorRuntime.monitor = previous
        }
    }
}
