package org.netplatform.core.common


enum class VpnState { STOPPED, STARTING, RUNNING, STOPPING, FAILED }

/** Why the controller is in [VpnState.FAILED]. Shown to the user, so every value needs a message. */
enum class VpnFailure {
    PERMISSION_DENIED,
    REVOKED,
    UNSUPPORTED_CONFIGURATION,
    TUN_ESTABLISH_FAILED,
    TUN_IO_FAILURE,
    SERVICE_STOPPED_UNEXPECTEDLY,
    ENGINE_START_FAILED,
    ENGINE_STOPPED_UNEXPECTEDLY,
    UNEXPECTED_ERROR,
}

data class VpnStatus(val state: VpnState, val failure: VpnFailure? = null) {
    init {
        require((state == VpnState.FAILED) == (failure != null)) {
            "A failure reason is required in FAILED and forbidden in every other state"
        }
    }

    val isActive: Boolean get() = state == VpnState.STARTING || state == VpnState.RUNNING

    companion object {
        val Initial = VpnStatus(VpnState.STOPPED)
    }
}

sealed interface VpnEvent {
    data object StartRequested : VpnEvent
    data object Established : VpnEvent
    data object StopRequested : VpnEvent
    data object Stopped : VpnEvent
    data object Revoked : VpnEvent
    data object ConsentDenied : VpnEvent
    data class Failed(val failure: VpnFailure) : VpnEvent
}

/** Pure transition function. An event that does not apply to the current state is ignored. */
object VpnStateMachine {
    fun reduce(current: VpnStatus, event: VpnEvent): VpnStatus {
        val state = current.state
        return when (event) {
            VpnEvent.StartRequested ->
                if (state == VpnState.STOPPED || state == VpnState.FAILED) VpnStatus(VpnState.STARTING) else current
            VpnEvent.Established ->
                if (state == VpnState.STARTING) VpnStatus(VpnState.RUNNING) else current
            VpnEvent.StopRequested -> when (state) {
                VpnState.STARTING, VpnState.RUNNING -> VpnStatus(VpnState.STOPPING)
                VpnState.FAILED -> VpnStatus.Initial
                else -> current
            }
            VpnEvent.Stopped ->
                if (state == VpnState.STOPPING) VpnStatus.Initial else current
            VpnEvent.Revoked ->
                if (current.isActive) VpnStatus(VpnState.FAILED, VpnFailure.REVOKED) else current
            VpnEvent.ConsentDenied ->
                if (state == VpnState.STOPPED || state == VpnState.FAILED) {
                    VpnStatus(VpnState.FAILED, VpnFailure.PERMISSION_DENIED)
                } else {
                    current
                }
            is VpnEvent.Failed ->
                if (current.isActive) VpnStatus(VpnState.FAILED, event.failure) else current
        }
    }
}
