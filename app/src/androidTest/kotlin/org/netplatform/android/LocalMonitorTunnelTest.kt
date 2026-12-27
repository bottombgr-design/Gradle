package org.netplatform.android

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlin.concurrent.thread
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
 * Local Monitor end to end: an app's UDP datagram is captured by the tunnel, relayed over the
 * device's own network by a protected socket, answered by an echo server on the device's own
 * address, and the reply comes back to the app. The monitor sees the flow. No remote gateway.
 */
@RunWith(AndroidJUnit4::class)
class LocalMonitorTunnelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var echo: DatagramSocket? = null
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

    /** An address of this device that is not loopback, so the forwarder (which refuses loopback) may use it. */
    private fun deviceAddress(): Inet4Address? = NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback && it.name != "tun0" }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>().firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }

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
        echo?.close()
        MonitorRuntime.monitor = previous
    }

    @Test(timeout = 120_000)
    fun udpIsRelayedLocallyAndMonitoredWithoutAnyRemoteGateway() {
        val address = deviceAddress()
        assumeTrue("the device has no non-loopback IPv4 address", address != null)
        val server = DatagramSocket(0).also { echo = it } // wildcard address, reachable through the device address
        thread(isDaemon = true) {
            val buf = ByteArray(2048)
            while (!server.isClosed) {
                val p = DatagramPacket(buf, buf.size)
                try { server.receive(p) } catch (_: java.io.IOException) { return@thread }
                val reply = "re:".toByteArray() + buf.copyOf(p.length)
                try { server.send(DatagramPacket(reply, reply.size, p.socketAddress)) } catch (_: java.io.IOException) { return@thread }
            }
        }

        val plan = (LocalMonitorTunnelPlan.create(listOf(IpPrefix(address!!.hostAddress!!, 32))) as DispatchingPlanResult.Ready).plan
        EngineTunnelRegistry.submit(plan)
        VpnLauncher.start(context)
        waitFor(VpnState.RUNNING)

        var reply: String? = null
        DatagramSocket().use { socket ->
            socket.soTimeout = 1_000
            val out = "local".toByteArray()
            for (attempt in 1..10) {
                socket.send(DatagramPacket(out, out.size, address, server.localPort))
                try {
                    val buf = ByteArray(2048)
                    val p = DatagramPacket(buf, buf.size)
                    socket.receive(p)
                    reply = String(buf, 0, p.length)
                    break
                } catch (_: SocketTimeoutException) { }
            }
        }
        assertEquals("re:local", reply)
        // The reply reaches the app a moment before the monitor is told about it.
        val end = System.currentTimeMillis() + 5_000
        while (monitor!!.liveFlows().none { it.bytesDown > 0 } && System.currentTimeMillis() < end) Thread.sleep(25)
        val flow = monitor!!.liveFlows().firstOrNull { it.destinationPort == server.localPort }
        assertTrue("monitor must see the relayed flow; flows=${monitor!!.liveFlows()}", flow != null && flow.bytesUp > 0 && flow.bytesDown > 0)
        assertEquals(null, VpnRuntime.status.value.failure)
        assertTrue(InetAddress.getByName(flow!!.destination) == address)
    }
}
