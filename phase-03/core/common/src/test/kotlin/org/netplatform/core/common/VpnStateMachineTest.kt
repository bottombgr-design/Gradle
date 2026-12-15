package org.netplatform.core.common


import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VpnStateMachineTest {
    private fun run(start: VpnStatus, vararg events: VpnEvent) =
        events.fold(start) { status, event -> VpnStateMachine.reduce(status, event) }

    @Test
    fun normalLifecycle() {
        assertEquals(VpnState.STARTING, run(VpnStatus.Initial, VpnEvent.StartRequested).state)
        assertEquals(VpnState.RUNNING, run(VpnStatus.Initial, VpnEvent.StartRequested, VpnEvent.Established).state)
        assertEquals(
            VpnStatus.Initial,
            run(VpnStatus.Initial, VpnEvent.StartRequested, VpnEvent.Established, VpnEvent.StopRequested, VpnEvent.Stopped),
        )
    }

    @Test
    fun failureCarriesItsReason() {
        val failed = run(VpnStatus.Initial, VpnEvent.StartRequested, VpnEvent.Failed(VpnFailure.TUN_ESTABLISH_FAILED))
        assertEquals(VpnStatus(VpnState.FAILED, VpnFailure.TUN_ESTABLISH_FAILED), failed)
    }

    @Test
    fun runningTunnelFailsOnIoErrorAndRevocation() {
        val running = run(VpnStatus.Initial, VpnEvent.StartRequested, VpnEvent.Established)
        assertEquals(VpnFailure.TUN_IO_FAILURE, run(running, VpnEvent.Failed(VpnFailure.TUN_IO_FAILURE)).failure)
        assertEquals(VpnFailure.REVOKED, run(running, VpnEvent.Revoked).failure)
    }

    @Test
    fun failedStateCanRetryOrBeCleared() {
        val failed = VpnStatus(VpnState.FAILED, VpnFailure.REVOKED)
        assertEquals(VpnState.STARTING, run(failed, VpnEvent.StartRequested).state)
        assertEquals(VpnStatus.Initial, run(failed, VpnEvent.StopRequested))
    }

    @Test
    fun consentDenialIsAFailureOnlyWhenIdle() {
        assertEquals(VpnFailure.PERMISSION_DENIED, run(VpnStatus.Initial, VpnEvent.ConsentDenied).failure)
        val running = run(VpnStatus.Initial, VpnEvent.StartRequested, VpnEvent.Established)
        assertEquals(running, run(running, VpnEvent.ConsentDenied))
    }

    @Test
    fun inapplicableEventsAreIgnored() {
        assertEquals(VpnStatus.Initial, run(VpnStatus.Initial, VpnEvent.Established))
        assertEquals(VpnStatus.Initial, run(VpnStatus.Initial, VpnEvent.Stopped))
        assertEquals(VpnStatus.Initial, run(VpnStatus.Initial, VpnEvent.Failed(VpnFailure.UNEXPECTED_ERROR)))
        val stopping = run(VpnStatus.Initial, VpnEvent.StartRequested, VpnEvent.StopRequested)
        assertEquals(stopping, run(stopping, VpnEvent.StartRequested))
        assertEquals(stopping, run(stopping, VpnEvent.Failed(VpnFailure.TUN_IO_FAILURE)))
    }

    @Test
    fun failureReasonRulesAreEnforced() {
        assertThrows(IllegalArgumentException::class.java) { VpnStatus(VpnState.FAILED) }
        assertThrows(IllegalArgumentException::class.java) { VpnStatus(VpnState.RUNNING, VpnFailure.REVOKED) }
    }
}
