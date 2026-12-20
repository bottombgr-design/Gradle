package org.netplatform.android

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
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
import org.netplatform.android.engine.XrayPlanResult
import org.netplatform.android.engine.XrayTunnelPlan
import org.netplatform.core.common.IpPrefix
import org.netplatform.core.common.VpnFailure
import org.netplatform.core.common.VpnState
import org.netplatform.core.engineapi.EngineLog
import org.netplatform.core.vpnservice.EngineTunnelRegistry
import org.netplatform.core.vpnservice.VpnLauncher
import org.netplatform.core.vpnservice.VpnRuntime
import org.netplatform.engines.xray.JniXrayBridge
import org.netplatform.engines.xray.XrayEngine
import org.netplatform.engines.xray.XrayLinkParser
import org.netplatform.engines.xray.XrayNativeBackend
import org.netplatform.engines.xray.XrayParseOutcome
import org.netplatform.engines.xray.XrayProfile

/**
 * The real VpnService running the real Xray engine, on a device.
 *
 * There is no proxy server here, so this proves the plumbing and not proxying: the tunnel comes
 * up, packets from an ordinary socket cross the system tunnel into Xray (counted by the engine),
 * and stopping, restarting and engine failure behave as the VPN service requires. Moving user
 * traffic through a real server is covered separately, against a server the owner controls.
 */
@RunWith(AndroidJUnit4::class)
class XrayTunnelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val late = LateBoundTunnelServices()
    private val log = EngineLog()
    private val backend = XrayNativeBackend(JniXrayBridge, late, late, log)
    private val routes = listOf(IpPrefix("198.18.5.0", 24))

    @Before
    fun setUp() {
        assumeTrue("libnpengines.so must load", JniXrayBridge.isLoaded)
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        ParcelFileDescriptor.AutoCloseInputStream(
            automation.executeShellCommand("appops set ${context.packageName} ACTIVATE_VPN allow"),
        ).use { it.readBytes() }
        assumeTrue("VPN consent could not be granted from the shell", VpnLauncher.prepareIntent(context) == null)
        VpnLauncher.stop(context)
        waitFor(VpnState.STOPPED)
    }

    @After
    fun tearDown() {
        VpnLauncher.stop(context)
        runCatching { waitFor(VpnState.STOPPED) }
    }

    /** A server address that accepts no connection: the engine starts, and dialing it fails. */
    private fun profile(host: String = "127.0.0.1"): XrayProfile {
        val port = DatagramSocket(0).use { it.localPort }
        val link = "vless://11111111-2222-3333-4444-555555555555@$host:$port?security=tls&sni=example.org"
        return (XrayLinkParser.parse("test-profile", "Test", link) as XrayParseOutcome.Success).profile
    }

    private fun plan(profile: XrayProfile, routes: List<IpPrefix> = this.routes) =
        XrayTunnelPlan.create(profile, routes, backend, late) { XrayEngine(backend, XrayTunnelPlan.DEFAULT_MTU) }

    private fun connect(profile: XrayProfile) {
        EngineTunnelRegistry.submit((plan(profile) as XrayPlanResult.Ready).plan)
        VpnLauncher.start(context)
    }

    private fun waitFor(state: VpnState, timeoutMillis: Long = 30_000) {
        val end = System.currentTimeMillis() + timeoutMillis
        while (VpnRuntime.status.value.state != state && System.currentTimeMillis() < end) Thread.sleep(50)
        val status = VpnRuntime.status.value
        assertEquals("waiting for $state, status is $status; engine log: ${log.exportText()}", state, status.state)
    }

    /** Sends to the routed range until Xray has counted bytes from the tunnel, like a retrying client. */
    private fun sendUntilEngineSeesIt() {
        DatagramSocket().use { socket ->
            val data = "probe".toByteArray()
            for (attempt in 1..40) {
                socket.send(DatagramPacket(data, data.size, InetAddress.getByName("198.18.5.5"), 9))
                Thread.sleep(250)
                if ((backend.statistics()?.sentBytes ?: 0L) > 0L) return
            }
        }
        error("no packet from the system tunnel reached Xray; stats=${backend.statistics()}; log: ${log.exportText()}")
    }

    @Test
    fun trafficFromTheSystemTunnelReachesXray() {
        connect(profile())
        waitFor(VpnState.RUNNING)
        sendUntilEngineSeesIt()
        assertNull(VpnRuntime.status.value.failure)
        assertTrue("the log must not contain the user id", !log.exportText().contains("11111111-2222"))
    }

    @Test
    fun disconnectStopsTheEngineAndReconnectingWorks() {
        connect(profile())
        waitFor(VpnState.RUNNING)
        assertNotNull(backend.packetPort)
        VpnLauncher.stop(context)
        waitFor(VpnState.STOPPED)
        val end = System.currentTimeMillis() + 10_000
        while (backend.packetPort != null && System.currentTimeMillis() < end) Thread.sleep(50)
        assertNull("the engine must be stopped after disconnect", backend.packetPort)
        assertNull(backend.statistics())

        connect(profile())
        waitFor(VpnState.RUNNING)
        sendUntilEngineSeesIt()
    }

    @Test
    fun anEngineThatStopsUnderTheTunnelFailsTheTunnelInsteadOfLeaking() {
        connect(profile())
        waitFor(VpnState.RUNNING)
        runBlocking { backend.stop() }
        waitFor(VpnState.FAILED)
        assertEquals(VpnFailure.ENGINE_STOPPED_UNEXPECTEDLY, VpnRuntime.status.value.failure)
    }

    @Test
    fun anEngineThatCannotStartFailsTheTunnelAndLeavesNothingRunning() {
        connect(profile("no-such-host.invalid"))
        waitFor(VpnState.FAILED)
        assertEquals(VpnFailure.ENGINE_START_FAILED, VpnRuntime.status.value.failure)
        assertNull(backend.packetPort)
    }

    @Test
    fun aFullTunnelIsRefusedBeforeAnythingStarts() {
        val rejected = plan(profile(), listOf(IpPrefix("0.0.0.0", 0))) as XrayPlanResult.Rejected
        assertTrue(rejected.reason.contains("kill switch"))
        assertEquals(VpnState.STOPPED, VpnRuntime.status.value.state)
    }
}
