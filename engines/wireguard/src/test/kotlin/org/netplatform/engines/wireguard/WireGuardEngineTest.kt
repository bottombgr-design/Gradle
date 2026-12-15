package org.netplatform.engines.wireguard


import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netplatform.core.engineapi.DiagnosticMethod
import org.netplatform.core.engineapi.DiagnosticResult
import org.netplatform.core.engineapi.EngineAvailability
import org.netplatform.core.engineapi.EngineError
import org.netplatform.core.engineapi.EngineErrorCode
import org.netplatform.core.engineapi.EngineRegistry
import org.netplatform.core.engineapi.EngineResult
import org.netplatform.core.engineapi.EngineState
import org.netplatform.core.engineapi.EngineStatistics
import org.netplatform.core.engineapi.HealthStatus

class WireGuardEngineTest {
    private class FakeBackend(var failWith: EngineError? = null, var handshakeAt: Long? = null) : WireGuardBackend {
        var started = 0
        var stopped = 0
        override val engineVersion = "fake-1"
        override fun availability() = EngineAvailability.Available
        override suspend fun start(profile: WireGuardProfile): EngineResult<Unit> {
            started++
            return failWith?.let { EngineResult.Failure(it) } ?: EngineResult.Success(Unit)
        }
        override suspend fun stop(): EngineResult<Unit> { stopped++; return EngineResult.Success(Unit) }
        override fun statistics() = EngineStatistics(10, 20, handshakeAt)
    }

    private var now = 1_000_000L
    private val profile = TestProfiles.profile()

    private fun engine(backend: WireGuardBackend) = WireGuardEngine(backend) { now }

    @Test
    fun fullLifecycleWithABackend() = runBlocking {
        val backend = FakeBackend(handshakeAt = now - 10_000)
        val e = engine(backend)
        assertEquals(EngineState.UNINITIALIZED, e.state.value.state)
        assertTrue(e.initialize() is EngineResult.Success)
        assertEquals(EngineState.READY, e.state.value.state)
        assertTrue(e.prepare(profile) is EngineResult.Success)
        val session = (e.connect() as EngineResult.Success).value
        assertEquals("p1", session.profileId)
        assertEquals(EngineState.CONNECTED, e.state.value.state)
        assertNotNull(e.collectStatistics())
        assertEquals(HealthStatus.HEALTHY, ((e.healthCheck() as EngineResult.Success).value).status)
        assertTrue(e.disconnect() is EngineResult.Success)
        assertEquals(EngineState.PREPARED, e.state.value.state)
        assertNull(e.collectStatistics())
        assertEquals(1, backend.stopped)
        // The profile stays prepared, so reconnecting works.
        assertTrue(e.connect() is EngineResult.Success)
        e.release()
        assertEquals(EngineState.UNINITIALIZED, e.state.value.state)
    }

    @Test
    fun staleOrMissingHandshakesAreNotCalledHealthy() = runBlocking {
        val backend = FakeBackend(handshakeAt = now - 10 * 60_000)
        val e = engine(backend)
        e.initialize(); e.prepare(profile); e.connect()
        assertEquals(HealthStatus.STALE, (e.healthCheck() as EngineResult.Success).value.status)
        backend.handshakeAt = null
        assertEquals(HealthStatus.UNKNOWN, (e.healthCheck() as EngineResult.Success).value.status)
    }

    @Test
    fun withoutABackendItValidatesButNeverConnects() = runBlocking {
        val e = engine(UnavailableWireGuardBackend)
        val init = e.initialize() as EngineResult.Failure
        assertEquals(EngineErrorCode.BACKEND_UNAVAILABLE, init.error.code)
        assertEquals(EngineState.UNAVAILABLE, e.state.value.state)
        assertTrue(e.validateConfiguration(profile).isValid)
        assertEquals(EngineErrorCode.BACKEND_UNAVAILABLE, (e.prepare(profile) as EngineResult.Failure).error.code)
        assertEquals(EngineErrorCode.INVALID_STATE, (e.connect() as EngineResult.Failure).error.code)
        assertTrue(e.disconnect() is EngineResult.Success)
    }

    @Test
    fun invalidProfilesAreRefusedAtPrepare() = runBlocking {
        val e = engine(FakeBackend())
        e.initialize()
        val bad = profile.copy(iface = profile.iface.copy(mtu = 10))
        assertFalse(e.validateConfiguration(bad).isValid)
        assertEquals(EngineErrorCode.INVALID_CONFIGURATION, (e.prepare(bad) as EngineResult.Failure).error.code)
        assertEquals(EngineState.READY, e.state.value.state)
    }

    @Test
    fun statesAreEnforced() = runBlocking {
        val e = engine(FakeBackend())
        assertEquals(EngineErrorCode.INVALID_STATE, (e.prepare(profile) as EngineResult.Failure).error.code)
        e.initialize()
        assertEquals(EngineErrorCode.INVALID_STATE, (e.connect() as EngineResult.Failure).error.code)
        e.prepare(profile); e.connect()
        assertEquals(EngineErrorCode.INVALID_STATE, (e.prepare(profile) as EngineResult.Failure).error.code)
    }

    @Test
    fun backendFailureMovesToFailedAndNeverLeaksSecrets() = runBlocking {
        val leaky = EngineError.of(EngineErrorCode.AUTHENTICATION_FAILED, "bad config: PrivateKey = ${TestProfiles.PRIVATE} and ${TestProfiles.PEER_2}")
        val e = engine(FakeBackend(failWith = leaky))
        e.initialize(); e.prepare(profile)
        val failure = e.connect() as EngineResult.Failure
        assertEquals(EngineErrorCode.AUTHENTICATION_FAILED, failure.error.code)
        assertEquals(EngineState.FAILED, e.state.value.state)
        assertFalse(failure.error.message.contains(TestProfiles.PRIVATE))
        assertFalse(e.state.value.toString().contains(TestProfiles.PRIVATE))
        // A failed engine can be disconnected and then reused.
        assertTrue(e.disconnect() is EngineResult.Success)
        assertEquals(EngineState.PREPARED, e.state.value.state)
    }

    @Test
    fun diagnosticsAreHonestAboutWhatWasNotRun() = runBlocking {
        val e = engine(UnavailableWireGuardBackend)
        e.initialize()
        val none = e.runDiagnostics()
        assertEquals(DiagnosticResult.NOT_RUN, none.first { it.method == DiagnosticMethod.CONFIG_VALIDATION }.result)
        val handshake = none.first { it.method == DiagnosticMethod.HANDSHAKE_ATTEMPT }
        assertEquals(DiagnosticResult.NOT_RUN, handshake.result)
        assertEquals(EngineErrorCode.BACKEND_UNAVAILABLE, handshake.errorCategory)
        assertTrue(none.all { it.timestampMillis == now && it.protocol == "WireGuard" })

        val live = engine(FakeBackend(handshakeAt = now - 1000))
        live.initialize(); live.prepare(profile)
        val before = live.runDiagnostics()
        assertEquals(DiagnosticResult.PASSED, before.first { it.method == DiagnosticMethod.CONFIG_VALIDATION }.result)
        assertEquals(DiagnosticResult.NOT_RUN, before.first { it.method == DiagnosticMethod.HANDSHAKE_RECENCY }.result)
        live.connect()
        val after = live.runDiagnostics()
        assertEquals(DiagnosticResult.PASSED, after.first { it.method == DiagnosticMethod.HANDSHAKE_RECENCY }.result)
        assertTrue(after.none { it.detail.contains(TestProfiles.PRIVATE) })
    }

    @Test
    fun factoryRegistersAndReportsAvailability() {
        val registry = EngineRegistry().apply { register(WireGuardEngineFactory()) }
        val entry = registry.entries().single()
        assertEquals("WireGuard", entry.descriptor.displayName)
        assertTrue(entry.availability is EngineAvailability.Unavailable)
        assertEquals(EngineErrorCode.BACKEND_UNAVAILABLE, (registry.create(WIREGUARD_ENGINE_ID) as EngineResult.Failure).error.code)
        assertTrue(entry.powerProfile.violations().isEmpty())

        val live = EngineRegistry().apply { register(WireGuardEngineFactory(FakeBackend())) }
        assertTrue(live.create(WIREGUARD_ENGINE_ID) is EngineResult.Success)
    }

    @Test
    fun powerProfileNeverAllowsAutomaticKeepaliveChanges() {
        val keepalive = WireGuardDescriptors.powerProfile.keepalive
        assertTrue(keepalive.userConfigurable)
        assertFalse(keepalive.automaticAdjustmentAllowed)
    }
}
