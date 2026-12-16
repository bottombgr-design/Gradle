package org.netplatform.core.common


enum class NetworkType { NONE, WIFI, CELLULAR, ETHERNET, OTHER }

/** What the UI shows. [validated] is Android's own confirmation of working internet access. */
data class NetworkSnapshot(val type: NetworkType, val validated: Boolean)

/** A network that is not our own VPN and could carry tunnel traffic. [id] is stable per network. */
data class NetworkCandidate(val id: Long, val type: NetworkType, val validated: Boolean)

object NetworkSelection {
    fun classify(wifi: Boolean, cellular: Boolean, ethernet: Boolean): NetworkType = when {
        ethernet -> NetworkType.ETHERNET
        wifi -> NetworkType.WIFI
        cellular -> NetworkType.CELLULAR
        else -> NetworkType.OTHER
    }

    /**
     * Validated networks first, then Ethernet, Wi-Fi, cellular, other; the lowest id breaks
     * ties so that the choice is deterministic.
     */
    fun selectUnderlying(candidates: Collection<NetworkCandidate>): NetworkCandidate? =
        candidates.minWithOrNull(
            compareByDescending<NetworkCandidate> { it.validated }
                .thenBy { rank(it.type) }
                .thenBy { it.id },
        )

    fun snapshotOf(selected: NetworkCandidate?): NetworkSnapshot =
        NetworkSnapshot(selected?.type ?: NetworkType.NONE, selected?.validated ?: false)

    private fun rank(type: NetworkType): Int = when (type) {
        NetworkType.ETHERNET -> 0
        NetworkType.WIFI -> 1
        NetworkType.CELLULAR -> 2
        NetworkType.OTHER -> 3
        NetworkType.NONE -> 4
    }
}
