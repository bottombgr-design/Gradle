package org.netplatform.engines.xray

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netplatform.core.engineapi.DiagnosticResult
import org.netplatform.core.engineapi.EngineAvailability
import org.netplatform.core.engineapi.EngineErrorCode
import org.netplatform.core.engineapi.EngineResult
import org.netplatform.core.engineapi.EngineState
import org.netplatform.core.engineapi.HealthStatus

class XrayEngineTest {
    private val bridge = XrayTestSupport.FakeBridge()
    private val backend = XrayNativeBackend(bridge, { listOf("198.51.100.7") }, { true })
    private val engine = XrayEngine(backend, 1400) { 42L }
    private val profile = XrayTestSupport.profile()

    private suspend fun connected() {
        assertTrue(engine.initialize() is EngineResult.Success)
        assertTrue(engine.prepare(profile) is EngineResult.Success)
        assertTrue(engine.connect() is EngineResult.Success)
    }

    @Test
    fun theLifecycleRunsInOrderAndIsRepeatable() = runBlocking {
        assertEquals(EngineState.UNINITIALIZED, engine.state.value.state)
        connected()
        assertEquals(EngineState.CONNECTED, engine.state.value.state)
        assertNotNull(engine.collectStatistics())
        assertTrue(engine.disconnect() is EngineResult.Success)
        assertEquals(EngineState.PREPARED, engine.state.value.state)
        assertNull(engine.collectStatistics())
        assertEquals(listOf(5), bridge.stopped)
        assertTrue(engine.connect() is EngineResult.Success)
        engine.release()
        assertEquals(EngineState.UNINITIALIZED, engine.state.value.state)
        assertEquals(listOf(5, 5), bridge.stopped)
    }

    @Test
    fun disconnectingWhenNotConnectedSucceeds() = runBlocking {
        assertTrue(engine.disconnect() is EngineResult.Success)
        assertEquals(EngineState.UNINITIALIZED, engine.state.value.state)
    }

    @Test
    fun orderIsEnforced() = runBlocking {
        assertEquals(EngineErrorCode.INVALID_STATE, ((engine.prepare(profile)) as EngineResult.Failure).error.code)
        engine.initialize()
        assertEquals(EngineErrorCode.INVALID_STATE, ((engine.connect()) as EngineResult.Failure).error.code)
    }

    @Test
    fun anInvalidProfileIsRefusedAtPrepare() = runBlocking {
        engine.initialize()
        val bad = profile.copy(server = XrayServer("bad host", 443))
        val failure = engine.prepare(bad) as EngineResult.Failure
        assertEquals(EngineErrorCode.INVALID_CONFIGURATION, failure.error.code)
        assertEquals(EngineState.READY, engine.state.value.state)
        assertFalse(engine.validateConfiguration(object : org.netplatform.core.engineapi.EngineConfiguration {
            override val engineId = XRAY_ENGINE_ID
            override val profileId = "x"
            override val schemaVersion = 1
        }).isValid)
    }

    @Test
    fun aFailedStartEndsInFailedWithARedactedError() = runBlocking {
        bridge.result = XrayStartResult.Failed(NativeXrayBridge.ERR_CONFIG, "bad ${XrayTestSupport.ID}")
        engine.initialize()
        engine.prepare(profile)
        val failure = engine.connect() as EngineResult.Failure
        assertEquals(EngineState.FAILED, engine.state.value.state)
        assertFalse(failure.error.message.contains(XrayTestSupport.ID))
        assertFalse(engine.state.value.error!!.message.contains(XrayTestSupport.ID))
        // A failed engine can be disconnected and tried again.
        assertTrue(engine.disconnect() is EngineResult.Success)
        assertEquals(EngineState.PREPARED, engine.state.value.state)
    }

    @Test
    fun anUnloadedLibraryMakesTheEngineUnavailable() = runBlocking {
        bridge.isLoaded = false
        val failure = engine.initialize() as EngineResult.Failure
        assertEquals(EngineErrorCode.BACKEND_UNAVAILABLE, failure.error.code)
        assertEquals(EngineState.UNAVAILABLE, engine.state.value.state)
        assertTrue(engine.prepare(profile) is EngineResult.Failure)
    }

    @Test
    fun healthIsNeverClaimedFromTrafficAlone() = runBlocking {
        assertEquals(HealthStatus.NOT_CONNECTED, (engine.healthCheck() as EngineResult.Success).value.status)
        connected()
        val health = (engine.healthCheck() as EngineResult.Success).value
        assertEquals(HealthStatus.UNKNOWN, health.status)
    }

    @Test
    fun diagnosticsSayWhatTheyCheckAndNothingMore() = runBlocking {
        val none = engine.runDiagnostics().single()
        assertEquals(DiagnosticResult.NOT_RUN, none.result)
        engine.initialize()
        engine.prepare(profile)
        val d = engine.runDiagnostics().single()
        assertEquals(DiagnosticResult.PASSED, d.result)
        assertTrue(d.detail.contains("does not show that the server is reachable"))
        assertEquals("Xray", d.protocol)
    }

    @Test
    fun theFactoryDeclaresWhatTheEngineCanDo() {
        val factory = XrayEngineFactory(backend)
        assertEquals("xray", factory.descriptor.id.value)
        assertEquals(XrayNativeBackend.XRAY_CORE_VERSION, factory.descriptor.engineVersion)
        assertEquals(EngineAvailability.Available, factory.availability())
        assertTrue(factory.powerProfile.violations().isEmpty())
        assertFalse(factory.powerProfile.keepalive.supported)
        assertTrue(factory.adapter.contract.maxQueuedPackets > 0)
        assertTrue(XrayEngineFactory().availability() is EngineAvailability.Unavailable)
        assertTrue(factory.create() is XrayEngine)
    }
}
