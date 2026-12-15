package org.netplatform.core.engineapi


import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * The contract shared by all engines. Implementations keep their own configuration,
 * credentials, logs and state. Methods other than [state] and [events] may be called from
 * any thread but are not required to be re-entrant.
 */
interface ProtocolEngine {
    val descriptor: EngineDescriptor
    val capabilities: EngineCapabilities
    val powerProfile: ProtocolPowerProfile
    val state: StateFlow<EngineStatus>
    val events: Flow<EngineEvent>

    suspend fun initialize(): EngineResult<Unit>

    /** Static checks only. Works even when the engine itself is unavailable. */
    fun validateConfiguration(configuration: EngineConfiguration): ValidationReport

    suspend fun prepare(configuration: EngineConfiguration): EngineResult<Unit>
    suspend fun connect(): EngineResult<EngineSession>

    /** Idempotent: disconnecting an engine that is not connected succeeds. */
    suspend fun disconnect(): EngineResult<Unit>

    suspend fun healthCheck(): EngineResult<EngineHealth>

    /** Null when nothing is connected. */
    fun collectStatistics(): EngineStatistics?

    suspend fun runDiagnostics(): List<EngineDiagnostic>
    suspend fun release()
}

/** Documents how an adapter handles data (spec 3.3). Every adapter must provide one. */
data class AdapterContract(
    val packetFormat: String,
    val ownership: String,
    val concurrency: String,
    val cancellation: String,
    val maxQueuedPackets: Int,
    val errorMapping: String,
    val statistics: String,
) {
    init {
        require(maxQueuedPackets > 0) { "Queues must be bounded" }
    }
}

interface EngineAdapter {
    val type: AdapterType
    val contract: AdapterContract
}

interface EngineFactory {
    val descriptor: EngineDescriptor
    val capabilities: EngineCapabilities
    val powerProfile: ProtocolPowerProfile
    val adapter: EngineAdapter
    fun availability(): EngineAvailability
    fun create(): ProtocolEngine
}
