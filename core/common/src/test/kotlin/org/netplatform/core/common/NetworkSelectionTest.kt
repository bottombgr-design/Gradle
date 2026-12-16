package org.netplatform.core.common


import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NetworkSelectionTest {
    private fun c(id: Long, type: NetworkType, validated: Boolean = true) = NetworkCandidate(id, type, validated)

    @Test
    fun classifyPrefersEthernetThenWifiThenCellular() {
        assertEquals(NetworkType.ETHERNET, NetworkSelection.classify(wifi = true, cellular = true, ethernet = true))
        assertEquals(NetworkType.WIFI, NetworkSelection.classify(wifi = true, cellular = true, ethernet = false))
        assertEquals(NetworkType.CELLULAR, NetworkSelection.classify(wifi = false, cellular = true, ethernet = false))
        assertEquals(NetworkType.OTHER, NetworkSelection.classify(wifi = false, cellular = false, ethernet = false))
    }

    @Test
    fun noCandidatesMeansNoNetwork() {
        assertNull(NetworkSelection.selectUnderlying(emptyList()))
        assertEquals(NetworkSnapshot(NetworkType.NONE, false), NetworkSelection.snapshotOf(null))
    }

    @Test
    fun validatedBeatsBetterTransport() {
        val picked = NetworkSelection.selectUnderlying(
            listOf(c(1, NetworkType.WIFI, validated = false), c(2, NetworkType.CELLULAR, validated = true)),
        )
        assertEquals(2L, picked?.id)
    }

    @Test
    fun transportOrderAppliesAmongEquals() {
        val picked = NetworkSelection.selectUnderlying(
            listOf(c(1, NetworkType.CELLULAR), c(2, NetworkType.WIFI), c(3, NetworkType.OTHER)),
        )
        assertEquals(NetworkType.WIFI, picked?.type)
    }

    @Test
    fun lowestIdBreaksTiesAndInputOrderDoesNotMatter() {
        val a = listOf(c(7, NetworkType.WIFI), c(3, NetworkType.WIFI))
        assertEquals(3L, NetworkSelection.selectUnderlying(a)?.id)
        assertEquals(3L, NetworkSelection.selectUnderlying(a.reversed())?.id)
    }

    @Test
    fun snapshotReportsValidation() {
        assertEquals(
            NetworkSnapshot(NetworkType.WIFI, false),
            NetworkSelection.snapshotOf(c(1, NetworkType.WIFI, validated = false)),
        )
    }
}
