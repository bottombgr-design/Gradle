package org.netplatform.engines.wireguard


import org.netplatform.core.engineapi.EngineAvailability
import org.netplatform.core.engineapi.EngineResult
import org.netplatform.core.engineapi.EngineStatistics
import org.netplatform.core.engineapi.UnavailableReason

/**
 * The boundary to whatever actually runs the WireGuard protocol. It must work inside the
 * application's single VpnService, using the tunnel and protected sockets the service owns.
 * It must not create a VpnService or a tunnel of its own.
 */
interface WireGuardBackend {
    val engineVersion: String?
    fun availability(): EngineAvailability
    suspend fun start(profile: WireGuardProfile): EngineResult<Unit>
    suspend fun stop(): EngineResult<Unit>
    fun statistics(): EngineStatistics?
}

/**
 * Used until a backend is embedded. The official wireguard-android library cannot serve:
 * its GoBackend starts its own VpnService, which this application may not have. See DECISIONS.md D-016.
 */
object UnavailableWireGuardBackend : WireGuardBackend {
    override val engineVersion: String? = null

    override fun availability() = EngineAvailability.Unavailable(
        UnavailableReason.NATIVE_BACKEND_NOT_INTEGRATED,
        "No WireGuard backend that can run inside the application's own VpnService is embedded yet",
    )

    override suspend fun start(profile: WireGuardProfile): EngineResult<Unit> =
        EngineResult.Failure(
            org.netplatform.core.engineapi.EngineError.of(
                org.netplatform.core.engineapi.EngineErrorCode.BACKEND_UNAVAILABLE,
                (availability()).detail,
            ),
        )

    override suspend fun stop(): EngineResult<Unit> = EngineResult.Success(Unit)

    override fun statistics(): EngineStatistics? = null
}
