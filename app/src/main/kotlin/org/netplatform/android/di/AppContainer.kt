package org.netplatform.android.di

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import org.netplatform.android.app.ThemePreferenceRepository
import org.netplatform.core.engineapi.EngineRegistry
import org.netplatform.core.networkstate.NetworkStateObserver
import org.netplatform.core.security.AesGcmCipher
import org.netplatform.data.encryptedconfig.AndroidKeystoreKeys
import org.netplatform.core.engineapi.EngineLog
import org.netplatform.android.engine.LateBoundTunnelServices
import org.netplatform.android.engine.WireGuardPlanResult
import org.netplatform.android.engine.WireGuardTunnelPlan
import org.netplatform.android.engine.XrayPlanResult
import org.netplatform.android.engine.XrayTunnelPlan
import org.netplatform.core.common.IpPrefix
import org.netplatform.engines.xray.JniXrayBridge
import org.netplatform.engines.xray.XrayEngine
import org.netplatform.engines.xray.XrayNativeBackend
import org.netplatform.engines.xray.XrayProfile
import org.netplatform.engines.xray.XrayProfileService
import org.netplatform.engines.xray.XrayProfileStore
import org.netplatform.engines.wireguard.JniWireGuardBridge
import org.netplatform.engines.wireguard.WireGuardEngine
import org.netplatform.engines.wireguard.StoredProfile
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
     * Protect and resolve requests from the engine go to whichever VPN service is running. With
     * none attached they fail, so an engine cannot open an unprotected socket (D-016).
     */
    val tunnelServices = LateBoundTunnelServices()

    private val wireGuardBackend: WireGuardNativeBackend by lazy {
        WireGuardNativeBackend(JniWireGuardBridge, resolver = tunnelServices, protector = tunnelServices, log = wireGuardLog)
    }

    val xrayLog: EngineLog = EngineLog()

    private val xrayBackend: XrayNativeBackend by lazy {
        XrayNativeBackend(JniXrayBridge, resolver = tunnelServices, protector = tunnelServices, log = xrayLog)
    }

    /**
     * A plan for the VPN service to run one Xray profile for the given destinations, or the
     * reason it cannot. Xray's tunnel has no routes of its own, so the caller names them.
     */
    fun xrayPlan(profile: XrayProfile, routes: List<IpPrefix>): XrayPlanResult =
        XrayTunnelPlan.create(profile, routes, xrayBackend, tunnelServices) {
            XrayEngine(xrayBackend, XrayTunnelPlan.DEFAULT_MTU)
        }

    /** Encrypted with the same Keystore key as the WireGuard profiles. Not backed up (see D-006). */
    val xrayProfiles: XrayProfileStore by lazy {
        XrayProfileStore(
            File(appContext.filesDir, "profiles/xray"),
            AesGcmCipher(AndroidKeystoreKeys.getOrCreate("np_profiles_v1")),
        )
    }

    val xrayProfileService: XrayProfileService by lazy { XrayProfileService(xrayProfiles) }

    /** A plan for one stored Xray profile and the destinations to send through it. */
    fun xrayPlan(profileId: String, routes: List<IpPrefix>): XrayPlanResult {
        val profile = xrayProfileService.load(profileId)
            ?: return XrayPlanResult.Rejected("The profile was not found or could not be read")
        return xrayPlan(profile, routes)
    }

    /**
     * A plan for the VPN service to run one stored WireGuard profile, or the reason it cannot.
     * Submit it with `EngineTunnelRegistry.submit`, then start the service.
     */
    fun wireGuardPlan(profileId: String): WireGuardPlanResult {
        val stored = wireGuardProfiles.load(profileId)
            ?: return WireGuardPlanResult.Rejected("The profile was not found")
        val profile = (stored as? StoredProfile.Loaded)?.profile
            ?: return WireGuardPlanResult.Rejected("The profile could not be read")
        // One engine per session, all over the one shared backend (one tunnel at a time).
        return WireGuardTunnelPlan.create(profile, wireGuardBackend, tunnelServices) { WireGuardEngine(wireGuardBackend) }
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
