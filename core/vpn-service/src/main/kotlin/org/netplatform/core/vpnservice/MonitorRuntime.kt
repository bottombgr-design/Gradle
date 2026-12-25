package org.netplatform.core.vpnservice

import org.netplatform.core.monitoring.FlowMonitor

/**
 * Where the app hands the service the monitor to use. It is process-wide, like [VpnRuntime]. When
 * it is null, or the monitor is disabled, the tunnel runs exactly as before: the monitor only
 * receives metadata and has no part in forwarding or policy.
 */
object MonitorRuntime {
    @Volatile
    var monitor: FlowMonitor? = null
}
