package org.netplatform.android

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.netplatform.core.common.VpnState
import org.netplatform.core.tun.TunReader
import org.netplatform.core.vpnservice.VpnLauncher
import org.netplatform.core.vpnservice.VpnRuntime

/**
 * These tests need VPN consent. They try to grant it through the shell; if the device does
 * not allow that, they are skipped (reported as skipped, not passed).
 */
@RunWith(AndroidJUnit4::class)
class VpnServiceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun grantConsentIfPossible() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        // Read the output to the end: closing the stream early returns before the command has run.
        ParcelFileDescriptor.AutoCloseInputStream(
            automation.executeShellCommand("appops set ${context.packageName} ACTIVATE_VPN allow"),
        ).use { it.readBytes() }
        assumeTrue("VPN consent could not be granted from the shell", VpnLauncher.prepareIntent(context) == null)
        VpnLauncher.stop(context)
        waitFor(VpnState.STOPPED)
    }

    @Test
    fun startAndStopReachTheExpectedStates() {
        VpnLauncher.start(context)
        waitFor(VpnState.RUNNING)
        VpnLauncher.stop(context)
        waitFor(VpnState.STOPPED)
        assertEquals(null, VpnRuntime.status.value.failure)
    }

    @Test
    fun repeatedStartStopLeaksNeitherDescriptorsNorThreads() {
        val before = openDescriptors()
        repeat(3) {
            VpnLauncher.start(context)
            waitFor(VpnState.RUNNING)
            VpnLauncher.stop(context)
            waitFor(VpnState.STOPPED)
        }
        assertFalse("tunnel reader thread still alive", readerAlive())
        val after = openDescriptors()
        assertTrue("descriptors before=$before after=$after", after <= before + 2)
    }

    @Test
    fun stopWhenAlreadyStoppedIsHarmless() {
        VpnLauncher.stop(context)
        waitFor(VpnState.STOPPED)
    }

    private fun openDescriptors() = File("/proc/self/fd").list()?.size ?: 0

    private fun readerAlive() = Thread.getAllStackTraces().keys.any { it.isAlive && it.name == TunReader.THREAD_NAME }

    private fun waitFor(state: VpnState) {
        val deadline = System.currentTimeMillis() + 10_000
        while (VpnRuntime.status.value.state != state && System.currentTimeMillis() < deadline) Thread.sleep(50)
        val status = VpnRuntime.status.value
        assertEquals("waiting for $state, status is $status", state, status.state)
    }
}
