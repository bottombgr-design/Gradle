package org.netplatform.engines.wireguard


import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netplatform.core.engineapi.EngineAvailability
import org.netplatform.core.engineapi.EngineErrorCode
import org.netplatform.core.engineapi.EngineResult

class NotLoadedWireGuardBridgeTest {
    private fun backend() = WireGuardNativeBackend(
        NotLoadedWireGuardBridge,
        resolver = { null },
        protector = { false },
    )

    @Test
    fun backendIsUnavailableAndRefusesToStart() = runBlocking {
        val b = backend()
        assertTrue(b.availability() is EngineAvailability.Unavailable)
        val r = b.start(TestProfiles.profile()) as EngineResult.Failure
        assertEquals(EngineErrorCode.BACKEND_UNAVAILABLE, r.error.code)
        assertNull(b.packetPort)
        assertNull(b.statistics())
    }

    @Test
    fun stopIsHarmlessAndTheFailureIsLogged() = runBlocking {
        val b = backend()
        b.start(TestProfiles.profile())
        assertTrue(b.stop() is EngineResult.Success)
        assertEquals(1, b.log.snapshot().size)
    }
}
