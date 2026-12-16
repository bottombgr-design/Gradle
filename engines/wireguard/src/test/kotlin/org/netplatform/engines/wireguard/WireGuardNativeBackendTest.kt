package org.netplatform.engines.wireguard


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
import org.netplatform.core.engineapi.EngineState

class WireGuardNativeBackendTest {
    private class FakeBridge : NativeWireGuardBridge {
        override var isLoaded = true
        override val nativeVersion = "native-test"
        var result: BridgeResult = BridgeResult.Started(7)
        var socketsToProtect = listOf(11, 12)
        var nativeLog: Pair<Int, String>? = null
        var config: String? = "rx_bytes=5\ntx_bytes=6\nlast_handshake_time_sec=100\nlast_handshake_time_nsec=0"
        val turnedOn = mutableListOf<String>()
        val turnedOff = mutableListOf<Int>()
        var mtuSeen = 0
        val sent = mutableListOf<Int>()
        override fun turnOn(uapiConfig: String, mtu: Int, callbacks: NativeCallbacks): BridgeResult {
            turnedOn += uapiConfig
            mtuSeen = mtu
            nativeLog?.let { callbacks.log(it.first, it.second) }
            if (result is BridgeResult.Started) {
                for (fd in socketsToProtect) {
                    if (!callbacks.protect(fd)) return BridgeResult.Failed(BridgeError.PROTECT_FAILED, "A WireGuard socket could not be protected from the VPN")
                }
            }
            return result
        }
        override fun turnOff(handle: Int) { turnedOff += handle }
        override fun statistics(handle: Int) = config
        override fun writeToTunnel(handle: Int, packet: ByteArray, length: Int): Boolean { sent += length; return true }
        override fun readFromTunnel(handle: Int, buffer: ByteArray, timeoutMillis: Long) = 0
    }

    private val bridge = FakeBridge()
    private val resolved = mutableListOf<String>()
    private val protectedFds = mutableListOf<Int>()
    private var protectOk = true
    private var resolution: List<String>? = listOf("198.51.100.7")
    private val profile = TestProfiles.profile(
        TestProfiles.config(peer = "PublicKey = ${TestProfiles.PEER}\nEndpoint = vpn.example.com:51820\nAllowedIPs = 10.0.0.0/24"),
    )

    private fun backend() = WireGuardNativeBackend(
        bridge,
        { host -> resolved += host; resolution },
        { fd -> protectedFds += fd; protectOk },
    ) { 1_000_000L }

    @Test
    fun startResolvesProtectsAndPassesAnIpEndpoint() = runBlocking {
        val b = backend()
        assertTrue(b.start(profile) is EngineResult.Success)
        assertEquals(listOf("vpn.example.com"), resolved)
        assertTrue("endpoint=198.51.100.7:51820" in bridge.turnedOn.single().lines())
        assertEquals(1420, bridge.mtuSeen)
        assertEquals(listOf(11, 12), protectedFds)
        assertNotNull(b.packetPort)
        assertEquals("native-test", b.engineVersion)
    }

    @Test
    fun ipEndpointsAreNotResolvedAndV6GetsBrackets() = runBlocking {
        val p = TestProfiles.profile(TestProfiles.config(peer = "PublicKey = ${TestProfiles.PEER}\nEndpoint = [2001:db8::5]:51820\nAllowedIPs = 10.0.0.0/24"))
        assertTrue(backend().start(p) is EngineResult.Success)
        assertTrue(resolved.isEmpty())
        assertTrue("endpoint=[2001:db8::5]:51820" in bridge.turnedOn.single().lines())
    }

    @Test
    fun resolutionFailureStopsBeforeAnythingStarts() = runBlocking {
        resolution = null
        val r = backend().start(profile) as EngineResult.Failure
        assertEquals(EngineErrorCode.DNS_FAILURE, r.error.code)
        assertTrue(bridge.turnedOn.isEmpty())
        resolution = listOf("not an address")
        assertEquals(EngineErrorCode.DNS_FAILURE, (backend().start(profile) as EngineResult.Failure).error.code)
    }

    @Test
    fun nativeFailuresMapToCodesAndNeverLeakKeys() = runBlocking {
        val leaky = "bad: private_key=${WireGuardUapi.hex(TestProfiles.PRIVATE)}"
        listOf(
            BridgeError.INVALID_CONFIGURATION to EngineErrorCode.INVALID_CONFIGURATION,
            BridgeError.TUNNEL_FAILURE to EngineErrorCode.RESOURCE_LIMIT,
            BridgeError.PROTECT_FAILED to EngineErrorCode.INTERNAL,
            BridgeError.INTERNAL to EngineErrorCode.INTERNAL,
        ).forEach { (e, code) ->
            bridge.result = BridgeResult.Failed(e, leaky)
            val r = backend().start(profile) as EngineResult.Failure
            assertEquals(code, r.error.code)
            assertFalse(r.error.message.contains(WireGuardUapi.hex(TestProfiles.PRIVATE)))
        }
        assertTrue(protectedFds.isEmpty())
    }

    @Test
    fun anUnprotectableSocketFailsTheStartAndLeavesNothingRunning() = runBlocking {
        protectOk = false
        val b = backend()
        val r = b.start(profile) as EngineResult.Failure
        assertEquals(EngineErrorCode.INTERNAL, r.error.code)
        assertTrue(r.error.message.contains("protected"))
        assertEquals(listOf(11), protectedFds) // stops at the first refusal
        assertTrue(bridge.turnedOff.isEmpty()) // the native side releases its own resources
        assertNull(b.packetPort)
        assertNull(b.statistics())
    }

    @Test
    fun everySocketIsPassedToTheProtector() = runBlocking {
        assertTrue(backend().start(profile) is EngineResult.Success)
        assertEquals(listOf(11, 12), protectedFds)
    }

    @Test
    fun nativeLogLinesAreRedactedIntoTheLog() = runBlocking {
        val hex = WireGuardUapi.hex(TestProfiles.PRIVATE)
        bridge.nativeLog = 1 to "peer failed private_key=$hex"
        val b = backend()
        b.start(profile)
        val text = b.log.exportText()
        assertTrue(text.contains("native:"))
        assertFalse(text.contains(hex))
    }

    @Test
    fun statisticsComeFromTheNativeStateOnlyWhileStarted() = runBlocking {
        val b = backend()
        assertNull(b.statistics())
        b.start(profile)
        val s = b.statistics()!!
        assertEquals(5L, s.receivedBytes)
        assertEquals(6L, s.sentBytes)
        assertEquals(100_000L, s.lastHandshakeAtMillis)
        bridge.config = null
        assertNull(b.statistics())
    }

    @Test
    fun stopIsIdempotentAndStartTwiceIsRefused() = runBlocking {
        val b = backend()
        b.start(profile)
        assertEquals(EngineErrorCode.INVALID_STATE, (b.start(profile) as EngineResult.Failure).error.code)
        assertTrue(b.stop() is EngineResult.Success)
        assertTrue(b.stop() is EngineResult.Success)
        assertEquals(listOf(7), bridge.turnedOff)
        assertNull(b.packetPort)
    }

    @Test
    fun packetPortForwardsToTheBridge() = runBlocking {
        val b = backend()
        b.start(profile)
        assertTrue(b.packetPort!!.send(ByteArray(40), 40))
        assertEquals(listOf(40), bridge.sent)
        assertEquals(0, b.packetPort!!.receive(ByteArray(10), 1))
    }

    @Test
    fun anUnloadedLibraryIsUnavailableAndRefusesToStart() = runBlocking {
        bridge.isLoaded = false
        val b = backend()
        assertTrue(b.availability() is EngineAvailability.Unavailable)
        assertEquals(EngineErrorCode.BACKEND_UNAVAILABLE, (b.start(profile) as EngineResult.Failure).error.code)
        assertTrue(bridge.turnedOn.isEmpty())
    }

    @Test
    fun worksBehindTheEngineLifecycle() = runBlocking {
        val engine = WireGuardEngineFactory(backend()).create()
        assertTrue(engine.initialize() is EngineResult.Success)
        assertTrue(engine.prepare(profile) is EngineResult.Success)
        assertTrue(engine.connect() is EngineResult.Success)
        assertEquals(EngineState.CONNECTED, engine.state.value.state)
        assertNotNull(engine.collectStatistics())
        engine.disconnect()
        assertEquals(listOf(7), bridge.turnedOff)
    }

    @Test
    fun logRecordsLifecycleAndFailuresWithoutSecrets() = runBlocking {
        val hex = WireGuardUapi.hex(TestProfiles.PRIVATE)
        bridge.result = BridgeResult.Failed(BridgeError.INTERNAL, "boom private_key=$hex")
        val failing = backend()
        failing.start(profile)
        val failText = failing.log.exportText()
        assertTrue(failText.contains("Start failed"))
        assertFalse(failText.contains(hex))

        bridge.result = BridgeResult.Started(7)
        val ok = backend()
        ok.start(profile)
        ok.stop()
        val messages = ok.log.snapshot().map { it.message }
        assertEquals(listOf("Tunnel started", "Tunnel stopped"), messages)
    }
}
