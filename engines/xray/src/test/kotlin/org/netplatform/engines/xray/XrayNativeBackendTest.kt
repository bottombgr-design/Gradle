package org.netplatform.engines.xray

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netplatform.core.engineapi.EngineAvailability
import org.netplatform.core.engineapi.EngineErrorCode
import org.netplatform.core.engineapi.EngineResult

class XrayNativeBackendTest {
    private val bridge = XrayTestSupport.FakeBridge()
    private val resolved = mutableListOf<String>()
    private val protectedFds = mutableListOf<Int>()
    private var protectOk = true
    private var resolution: List<String>? = listOf("198.51.100.7")
    private val profile = XrayTestSupport.profile()

    private fun backend() = XrayNativeBackend(
        bridge,
        { host -> resolved += host; resolution },
        { fd -> protectedFds += fd; protectOk },
    )

    private fun failure(r: EngineResult<Unit>) = (r as EngineResult.Failure).error

    @Test
    fun startResolvesBuildsTheConfigurationAndProtectsEverySocket() = runBlocking {
        val b = backend()
        assertTrue(b.start(profile, 1400) is EngineResult.Success)
        assertEquals(listOf("vpn.example.com"), resolved)
        assertEquals(1400, bridge.mtuSeen)
        assertEquals(listOf(21, 22), protectedFds)
        val config = MiniJson.obj(bridge.started.single())
        val out = (config["outbounds"] as List<*>).single() as Map<*, *>
        val vnext = ((out["settings"] as Map<*, *>)["vnext"] as List<*>).single() as Map<*, *>
        assertEquals("198.51.100.7", vnext["address"])
        val reality = (out["streamSettings"] as Map<*, *>)["realitySettings"] as Map<*, *>
        assertEquals("front.example.net", reality["serverName"])
        assertNotNull(b.packetPort)
        assertEquals(XrayNativeBackend.XRAY_CORE_VERSION, b.engineVersion)
    }

    @Test
    fun anIpServerIsNotResolved() = runBlocking {
        val p = XrayTestSupport.profile("vless://${XrayTestSupport.ID}@203.0.113.9:443?security=tls&sni=example.org")
        assertTrue(backend().start(p, 1400) is EngineResult.Success)
        assertTrue(resolved.isEmpty())
    }

    @Test
    fun anUnresolvableServerFailsBeforeAnythingStarts() = runBlocking {
        resolution = null
        val error = failure(backend().start(profile, 1400))
        assertEquals(EngineErrorCode.DNS_FAILURE, error.code)
        assertTrue(bridge.started.isEmpty())
        resolution = listOf("not-an-ip")
        assertEquals(EngineErrorCode.DNS_FAILURE, failure(backend().start(profile, 1400)).code)
        assertTrue(bridge.started.isEmpty())
    }

    @Test
    fun aSocketThatCannotBeProtectedFailsTheStartAndLeavesNothing() = runBlocking {
        protectOk = false
        val b = backend()
        val error = failure(b.start(profile, 1400))
        assertEquals(EngineErrorCode.INTERNAL, error.code)
        assertNull(b.packetPort)
        assertNull(b.statistics())
    }

    @Test
    fun nativeFailuresMapToErrorCodesAndNeverQuoteTheProfile() = runBlocking {
        val id = XrayTestSupport.ID
        for ((code, expected) in listOf(
            NativeXrayBridge.ERR_CONFIG to EngineErrorCode.INVALID_CONFIGURATION,
            NativeXrayBridge.ERR_INVALID_ARGUMENT to EngineErrorCode.INVALID_CONFIGURATION,
            NativeXrayBridge.ERR_ALREADY_RUNNING to EngineErrorCode.INVALID_STATE,
            NativeXrayBridge.ERR_INTERNAL to EngineErrorCode.INTERNAL,
        )) {
            bridge.result = XrayStartResult.Failed(code, "failed for $id with key ${XrayTestSupport.KEY}")
            val b = backend()
            val error = failure(b.start(profile, 1400))
            assertEquals(expected, error.code)
            assertFalse(error.message, error.message.contains(id))
            assertFalse(error.message, error.message.contains(XrayTestSupport.KEY))
            assertFalse(b.log.snapshot().joinToString { it.message }.contains(id))
            assertNull(b.packetPort)
        }
    }

    @Test
    fun anUnloadedLibraryIsUnavailableAndRefusesToStart() = runBlocking {
        bridge.isLoaded = false
        val b = backend()
        assertTrue(b.availability() is EngineAvailability.Unavailable)
        assertNull(b.engineVersion)
        assertEquals(EngineErrorCode.BACKEND_UNAVAILABLE, failure(b.start(profile, 1400)).code)
    }

    @Test
    fun aSecondStartIsRefusedAndStopIsIdempotent() = runBlocking {
        val b = backend()
        assertTrue(b.start(profile, 1400) is EngineResult.Success)
        assertEquals(EngineErrorCode.INVALID_STATE, failure(b.start(profile, 1400)).code)
        assertTrue(b.stop() is EngineResult.Success)
        assertTrue(b.stop() is EngineResult.Success)
        assertEquals(listOf(5), bridge.stopped)
        assertNull(b.packetPort)
    }

    @Test
    fun statisticsAreMappedAndOnlyWhileStarted() = runBlocking {
        val b = backend()
        assertNull(b.statistics())
        b.start(profile, 1400)
        val s = b.statistics()!!
        assertEquals(200L, s.receivedBytes)
        assertEquals(300L, s.sentBytes)
        assertNull(s.lastHandshakeAtMillis)
        assertEquals(3L, b.droppedAndRefused())
        bridge.stats = null
        assertNull(b.statistics())
    }

    @Test
    fun thePacketPortReachesTheBridge() = runBlocking {
        val b = backend()
        b.start(profile, 1400)
        val port = b.packetPort!!
        assertTrue(port.send(ByteArray(60), 60))
        assertEquals(listOf(60), bridge.sentLengths)
        assertEquals(0, port.receive(ByteArray(10), 1))
    }
}
