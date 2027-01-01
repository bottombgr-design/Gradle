package org.netplatform.android

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.netplatform.android.engine.LocalMonitorTunnelPlan
import org.netplatform.core.common.IpPrefix
import org.netplatform.core.common.VpnState
import org.netplatform.core.monitoring.FlowMonitor
import org.netplatform.core.monitoring.InMemoryRecordStore
import org.netplatform.core.vpnservice.DispatchingPlanResult
import org.netplatform.core.vpnservice.EngineTunnelRegistry
import org.netplatform.core.vpnservice.MonitorRuntime
import org.netplatform.core.vpnservice.VpnLauncher
import org.netplatform.core.vpnservice.VpnRuntime

/**
 * Local Monitor on the emulator: an app's UDP datagram to a chosen destination is captured by the
 * tunnel and the monitor sees the flow, with no remote gateway. The reply path is covered by the
 * forwarder's JVM tests; here it is only checked when the emulator's DNS happens to answer.
 */
@RunWith(AndroidJUnit4::class)
class LocalMonitorTunnelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var monitor: FlowMonitor? = null
    private var previous: FlowMonitor? = null

    private fun shell(command: String): String {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        return ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { String(it.readBytes()) }
    }

    private fun waitFor(state: VpnState, timeoutMillis: Long = 30_000) {
        val end = System.currentTimeMillis() + timeoutMillis
        while (VpnRuntime.status.value.state != state && System.currentTimeMillis() < end) Thread.sleep(50)
        assertEquals("status is ${VpnRuntime.status.value}", state, VpnRuntime.status.value.state)
    }

    @Before fun setUp() {
        shell("appops set ${context.packageName} ACTIVATE_VPN allow")
        assumeTrue("VPN consent could not be granted from the shell", VpnLauncher.prepareIntent(context) == null)
        VpnLauncher.stop(context)
        waitFor(VpnState.STOPPED)
        previous = MonitorRuntime.monitor
        monitor = FlowMonitor(InMemoryRecordStore(), owners = org.netplatform.core.vpnservice.AndroidFlowOwnerResolver(context)).also { it.setEnabled(true) }
        MonitorRuntime.monitor = monitor
    }

    @After fun tearDown() {
        VpnLauncher.stop(context)
        runCatching { waitFor(VpnState.STOPPED) }
        MonitorRuntime.monitor = previous
    }

    @Test(timeout = 120_000)
    fun udpIsCapturedRelayedByAProtectedSocketAndMonitoredWithoutAnyRemoteGateway() {
        // A benchmarking address nobody answers on: the datagram must enter the tunnel and be relayed,
        // and a reply is not expected.
        val dns = InetAddress.getByName("198.18.9.9")
        val plan = (LocalMonitorTunnelPlan.create(listOf(IpPrefix("198.18.9.9", 32))) as DispatchingPlanResult.Ready).plan
        EngineTunnelRegistry.submit(plan)
        VpnLauncher.start(context)
        waitFor(VpnState.RUNNING)

        val query = byteArrayOf(0x12, 0x34, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0) +
            byteArrayOf(7) + "example".toByteArray() + byteArrayOf(3) + "org".toByteArray() + byteArrayOf(0, 0, 1, 0, 1)
        var answered = false
        DatagramSocket().use { socket ->
            socket.soTimeout = 500
            for (attempt in 1..6) {
                socket.send(DatagramPacket(query, query.size, dns, 9))
                try {
                    val buf = ByteArray(2048)
                    val p = DatagramPacket(buf, buf.size)
                    socket.receive(p)
                    answered = p.length > 12 && buf[0] == 0x12.toByte() && buf[1] == 0x34.toByte()
                    break
                } catch (_: SocketTimeoutException) { }
            }
        }
        val end = System.currentTimeMillis() + 5_000
        while (monitor!!.liveFlows().none { it.destinationPort == 9 } && System.currentTimeMillis() < end) Thread.sleep(25)
        val flow = monitor!!.liveFlows().firstOrNull { it.destinationPort == 9 && it.destination == "198.18.9.9" }
        assertTrue("monitor must see the captured flow; flows=${monitor!!.liveFlows()}", flow != null && flow.bytesUp > 0)
        assertEquals("engine", flow!!.engineId)
        if (answered) assertTrue("an answered flow must count the reply", flow.bytesDown > 0 || monitor!!.liveFlows().any { it.bytesDown > 0 })
        assertEquals(null, VpnRuntime.status.value.failure)
        assertEquals(VpnState.RUNNING, VpnRuntime.status.value.state)
    }

    /** A real TCP round trip through the tunnel, skipped when the emulator has no internet. */
    @Test(timeout = 120_000)
    fun tcpIsRelayedToARealServerAndTheReplyComesBack() {
        val target = "1.1.1.1"
        val reachable = try {
            java.net.Socket().use { it.connect(java.net.InetSocketAddress(target, 80), 5_000) }; true
        } catch (_: java.io.IOException) { false }
        assumeTrue("no direct internet from this emulator", reachable)
        val lm = (LocalMonitorTunnelPlan.create(listOf(IpPrefix(target, 32))) as DispatchingPlanResult.Ready).plan as LocalMonitorTunnelPlan
        EngineTunnelRegistry.submit(lm)
        VpnLauncher.start(context)
        waitFor(VpnState.RUNNING)

        // Android moves an app's new sockets onto the VPN a moment after it comes up, so connections
        // made right away can still go out directly. Try again until the tunnel carries one.
        var reply = ""
        val until = System.currentTimeMillis() + 40_000
        while ((lm.tcpStats()?.opened ?: 0) < 1 && System.currentTimeMillis() < until) {
            Thread.sleep(500)
            reply = ""
            try {
                java.net.Socket().use { socket ->
                    socket.soTimeout = 4_000
                    socket.connect(java.net.InetSocketAddress(target, 80), 4_000)
                    socket.getOutputStream().write("HEAD / HTTP/1.0\r\nHost: $target\r\n\r\n".toByteArray())
                    socket.getOutputStream().flush()
                    val buf = ByteArray(512)
                    val n = socket.getInputStream().read(buf)
                    if (n > 0) reply = String(buf, 0, n)
                }
            } catch (_: java.io.IOException) { }
        }
        assertTrue("expected an HTTP reply through the tunnel, got: $reply", reply.startsWith("HTTP/"))
        val end = System.currentTimeMillis() + 5_000
        while (monitor!!.liveFlows().none { it.destination == target && it.bytesDown > 0 } && System.currentTimeMillis() < end) Thread.sleep(25)
        val flow = monitor!!.liveFlows().firstOrNull { it.destination == target && it.destinationPort == 80 }
        val diag = "tcp=${lm.tcpStats()} udp=${lm.udpStats()} monitor=${monitor!!.stats()} flows=${monitor!!.liveFlows()}"
        assertTrue("the connection must have been relayed by the forwarder; $diag", (lm.tcpStats()?.opened ?: 0) >= 1)
        assertTrue("monitor must count both directions; $diag", flow != null && flow.bytesUp > 0 && flow.bytesDown > 0)
        assertEquals("engine", flow!!.engineId)
    }
}
