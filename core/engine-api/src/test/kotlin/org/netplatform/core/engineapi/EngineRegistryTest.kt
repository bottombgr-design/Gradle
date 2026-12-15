package org.netplatform.core.engineapi


import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineRegistryTest {
    private val id = EngineId("fake")
    private val contract = AdapterContract("ip", "engine", "one thread", "close", 64, "codes", "counters")
    private val adapter = object : EngineAdapter {
        override val type = AdapterType.IP_TUNNEL
        override val contract = this@EngineRegistryTest.contract
    }
    private val keepalive = KeepalivePower(true, 0, 100, userConfigurable = true, automaticAdjustmentAllowed = false)

    private fun factory(
        availability: EngineAvailability = EngineAvailability.Available,
        power: ProtocolPowerProfile = ProtocolPowerProfile(id, keepalive, 30, true),
        engineId: EngineId = id,
    ) = object : EngineFactory {
        override val descriptor = EngineDescriptor(engineId, "Fake", AdapterType.IP_TUNNEL, null)
        override val capabilities = EngineCapabilities(AdapterType.IP_TUNNEL, true, false, setOf(Transport.UDP), false, null)
        override val powerProfile = power
        override val adapter = this@EngineRegistryTest.adapter
        override fun availability() = availability
        override fun create(): ProtocolEngine = error("not needed")
    }

    @Test
    fun idsAreValidated() {
        assertThrows(IllegalArgumentException::class.java) { EngineId("Wire Guard") }
        assertThrows(IllegalArgumentException::class.java) { EngineId("") }
        assertEquals("amnezia-wg", EngineId("amnezia-wg").value)
    }

    @Test
    fun registrationOrderAndCapabilitiesAreKept() {
        val registry = EngineRegistry()
        registry.register(factory(engineId = EngineId("b"), power = ProtocolPowerProfile(EngineId("b"), keepalive, 30, true)))
        registry.register(factory(engineId = EngineId("a"), power = ProtocolPowerProfile(EngineId("a"), keepalive, 30, true)))
        assertEquals(listOf("b", "a"), registry.entries().map { it.descriptor.id.value })
        assertEquals(setOf(Transport.UDP), registry.capabilitiesOf(EngineId("a"))?.transports)
        assertNull(registry.capabilitiesOf(EngineId("zzz")))
    }

    @Test
    fun duplicateRegistrationIsRefused() {
        val registry = EngineRegistry().apply { register(factory()) }
        assertThrows(IllegalArgumentException::class.java) { registry.register(factory()) }
    }

    @Test
    fun unacceptablePowerProfilesAreRefused() {
        val auto = keepalive.copy(automaticAdjustmentAllowed = true)
        val tooFast = ProtocolPowerProfile(id, keepalive, 1, true)
        val inverted = ProtocolPowerProfile(id, keepalive.copy(protocolMinSeconds = 50, protocolMaxSeconds = 10), 30, true)
        val phantom = ProtocolPowerProfile(id, KeepalivePower(false, null, null, userConfigurable = true, automaticAdjustmentAllowed = false), 30, true)
        listOf(ProtocolPowerProfile(id, auto, 30, true), tooFast, inverted, phantom).forEach {
            assertThrows(IllegalArgumentException::class.java) { EngineRegistry().register(factory(power = it)) }
        }
        assertTrue(ProtocolPowerProfile(id, keepalive, 30, true).violations().isEmpty())
    }

    @Test
    fun mismatchedPowerProfileOwnerIsRefused() {
        val other = ProtocolPowerProfile(EngineId("other"), keepalive, 30, true)
        assertThrows(IllegalArgumentException::class.java) { EngineRegistry().register(factory(power = other)) }
    }

    @Test
    fun unavailableEnginesCannotBeCreated() {
        val registry = EngineRegistry().apply {
            register(factory(EngineAvailability.Unavailable(UnavailableReason.NATIVE_BACKEND_NOT_INTEGRATED, "no backend")))
        }
        val result = registry.create(id) as EngineResult.Failure
        assertEquals(EngineErrorCode.BACKEND_UNAVAILABLE, result.error.code)
        assertEquals(EngineErrorCode.INVALID_CONFIGURATION, (registry.create(EngineId("zzz")) as EngineResult.Failure).error.code)
    }

    @Test
    fun errorsAndStatusAreConsistent() {
        assertThrows(IllegalArgumentException::class.java) { EngineStatus(EngineState.FAILED) }
        assertThrows(IllegalArgumentException::class.java) {
            EngineStatus(EngineState.READY, EngineError.of(EngineErrorCode.INTERNAL, "x"))
        }
        val e = EngineError.of(EngineErrorCode.INTERNAL, "PrivateKey = abcdefghijklmnop failed")
        assertTrue(!e.message.contains("abcdefghijklmnop"))
    }
}
