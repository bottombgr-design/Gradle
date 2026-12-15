package org.netplatform.android.di

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import org.netplatform.android.app.ThemePreferenceRepository
import org.netplatform.core.engineapi.EngineRegistry
import org.netplatform.core.networkstate.NetworkStateObserver
import org.netplatform.core.security.AesGcmCipher
import org.netplatform.data.encryptedconfig.AndroidKeystoreKeys
import org.netplatform.core.engineapi.EngineLog
import org.netplatform.engines.wireguard.NotLoadedWireGuardBridge
import org.netplatform.engines.wireguard.WireGuardEngineFactory
import org.netplatform.engines.wireguard.WireGuardNativeBackend
import org.netplatform.engines.wireguard.WireGuardProfileService
import org.netplatform.engines.wireguard.WireGuardProfileStore
import java.io.File

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** Application-scoped object graph, wired by hand. See DECISIONS.md, D-003. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /** Engines are registered here, the only place that knows the protocol modules. */
    val engineRegistry: EngineRegistry by lazy {
        EngineRegistry().apply { register(WireGuardEngineFactory(wireGuardBackend)) }
    }

    val wireGuardLog: EngineLog = EngineLog()

    /**
     * Placeholders that fail closed until the native library (D-016, option C) and the VPN
     * service hook-up exist: the bridge is "not loaded", nothing can be resolved, and no
     * socket can be protected. Replace these three together; do not replace one alone.
     */
    private val wireGuardBackend: WireGuardNativeBackend by lazy {
        WireGuardNativeBackend(NotLoadedWireGuardBridge, resolver = { null }, protector = { false }, log = wireGuardLog)
    }

    /** Encrypted with a Keystore key. Not backed up (see D-006). */
    val wireGuardProfiles: WireGuardProfileStore by lazy {
        WireGuardProfileStore(
            File(appContext.filesDir, "profiles/wireguard"),
            AesGcmCipher(AndroidKeystoreKeys.getOrCreate("np_profiles_v1")),
        )
    }

    val wireGuardProfileService: WireGuardProfileService by lazy { WireGuardProfileService(wireGuardProfiles) }

    val networkObserver: NetworkStateObserver by lazy { NetworkStateObserver.getInstance(appContext) }

    val themePreferences: ThemePreferenceRepository by lazy {
        ThemePreferenceRepository(appContext.settingsDataStore)
    }
}
