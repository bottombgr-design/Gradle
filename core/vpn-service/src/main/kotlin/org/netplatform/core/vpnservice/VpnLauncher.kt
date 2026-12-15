package org.netplatform.core.vpnservice


import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat

object VpnLauncher {
    /** Non-null when the user must still grant VPN consent. Launch it for a result. */
    fun prepareIntent(context: Context): Intent? = VpnService.prepare(context)

    /** Call only when consent is granted. */
    fun start(context: Context) {
        ContextCompat.startForegroundService(context, command(context, NetworkPlatformVpnService.ACTION_START))
    }

    fun stop(context: Context) {
        context.startService(command(context, NetworkPlatformVpnService.ACTION_STOP))
    }

    private fun command(context: Context, action: String) =
        Intent(context, NetworkPlatformVpnService::class.java).setAction(action)
}
