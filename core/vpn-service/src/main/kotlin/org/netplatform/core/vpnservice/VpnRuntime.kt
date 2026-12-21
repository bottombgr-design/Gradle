package org.netplatform.core.vpnservice


import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.netplatform.core.common.VpnEvent
import org.netplatform.core.common.VpnStateMachine
import org.netplatform.core.common.VpnStatus
import org.netplatform.core.tun.TunCounters

/**
 * Process-wide controller state. The service writes it; the UI reads it. After process death
 * it starts again at STOPPED, which matches reality because the tunnel dies with the process.
 */
object VpnRuntime {
    private val _status = MutableStateFlow(VpnStatus.Initial)
    private val _counters = MutableStateFlow<TunCounters?>(null)

    private val _failedEngines = MutableStateFlow<Set<String>>(emptySet())

    val status: StateFlow<VpnStatus> = _status

    /**
     * Engines that have failed while others keep running (multi-engine tunnels). Their traffic is
     * refused, not rerouted. Empty when no tunnel is running or every engine is healthy.
     */
    val failedEngines: StateFlow<Set<String>> = _failedEngines

    /** Null unless a tunnel is running. */
    val counters: StateFlow<TunCounters?> = _counters

    /** How many collectors watch [counters]. The service samples only while this is above zero. */
    internal val counterWatchers: StateFlow<Int> = _counters.subscriptionCount

    fun dispatch(event: VpnEvent): VpnStatus {
        _status.update { VpnStateMachine.reduce(it, event) }
        return _status.value
    }

    internal fun publishFailedEngines(ids: Set<String>) {
        _failedEngines.value = ids
    }

    internal fun publishCounters(counters: TunCounters?) {
        _counters.value = counters
    }
}
