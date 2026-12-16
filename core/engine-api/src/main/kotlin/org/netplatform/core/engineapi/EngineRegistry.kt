package org.netplatform.core.engineapi


data class RegisteredEngine(
    val descriptor: EngineDescriptor,
    val capabilities: EngineCapabilities,
    val powerProfile: ProtocolPowerProfile,
    val availability: EngineAvailability,
)

/** Holds engine factories in registration order, and doubles as the capability registry. */
class EngineRegistry {
    private val factories = LinkedHashMap<EngineId, EngineFactory>()

    fun register(factory: EngineFactory) {
        val id = factory.descriptor.id
        require(id !in factories) { "Engine $id is already registered" }
        require(factory.powerProfile.engineId == id) { "Power profile belongs to another engine" }
        require(factory.capabilities.adapterType == factory.descriptor.adapterType) {
            "Capabilities and descriptor disagree about the adapter type"
        }
        require(factory.adapter.type == factory.descriptor.adapterType) {
            "Adapter and descriptor disagree about the adapter type"
        }
        val violations = factory.powerProfile.violations()
        require(violations.isEmpty()) { "Power profile for $id is not acceptable: ${violations.joinToString()}" }
        factories[id] = factory
    }

    /** Availability is read at call time, so it can change between calls. */
    fun entries(): List<RegisteredEngine> = factories.values.map {
        RegisteredEngine(it.descriptor, it.capabilities, it.powerProfile, it.availability())
    }

    fun capabilitiesOf(id: EngineId): EngineCapabilities? = factories[id]?.capabilities

    /** Refuses to create an engine that is unavailable. */
    fun create(id: EngineId): EngineResult<ProtocolEngine> {
        val factory = factories[id]
            ?: return EngineResult.Failure(EngineError.of(EngineErrorCode.INVALID_CONFIGURATION, "Unknown engine"))
        return when (val availability = factory.availability()) {
            EngineAvailability.Available -> EngineResult.Success(factory.create())
            is EngineAvailability.Unavailable ->
                EngineResult.Failure(EngineError.of(EngineErrorCode.BACKEND_UNAVAILABLE, availability.detail))
        }
    }
}
