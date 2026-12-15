package org.netplatform.android

import android.app.Application
import org.netplatform.android.di.AppContainer

class NetworkPlatformApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
