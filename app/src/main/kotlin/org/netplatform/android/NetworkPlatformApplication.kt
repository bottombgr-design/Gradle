package org.netplatform.android

import android.app.Application
import org.netplatform.android.di.AppContainer

class NetworkPlatformApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        // Hands the monitor to the VPN service and applies the saved on/off choice before any tunnel starts.
        container.trafficController
    }
}
