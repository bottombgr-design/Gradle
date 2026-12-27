package org.netplatform.android.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationStateTest {
    @Test
    fun fivePrimaryDestinationsInSpecOrder() = assertEquals(
        listOf("dashboard", "engines", "scanner", "applications", "more"),
        Destination.primaries.map { it.route },
    )

    @Test
    fun moreContainsTrafficRulesAndSettings() = assertEquals(
        listOf(Destination.TRAFFIC, Destination.RULES, Destination.SETTINGS),
        Destination.entries.filter { it.parent == Destination.MORE },
    )

    @Test
    fun engineDetailLivesUnderEnginesAndHighlightsIt() {
        assertEquals(Destination.ENGINES, Destination.WIREGUARD.parent)
        assertEquals(Destination.ENGINES, Destination.WIREGUARD.primary)
        assertEquals(Destination.ENGINES, Destination.WIREGUARD.back())
        assertEquals(Destination.ENGINES, Destination.XRAY.parent)
        assertEquals(Destination.ENGINES, Destination.XRAY.primary)
        assertEquals(Destination.ENGINES, Destination.XRAY.back())
        assertEquals(Destination.ENGINES, Destination.COMBINED.parent)
        assertEquals(Destination.ENGINES, Destination.COMBINED.back())
        assertEquals(Destination.ENGINES, Destination.LOCAL.parent)
        assertEquals(Destination.ENGINES, Destination.LOCAL.back())
    }

    @Test
    fun backLeadsToParentThenDashboardThenOut() {
        assertEquals(Destination.MORE, Destination.SETTINGS.back())
        assertEquals(Destination.DASHBOARD, Destination.MORE.back())
        assertEquals(Destination.DASHBOARD, Destination.SCANNER.back())
        assertNull(Destination.DASHBOARD.back())
    }

    @Test
    fun routesRoundTripAndUnknownFallsBack() {
        Destination.entries.forEach { assertEquals(it, Destination.fromRoute(it.route)) }
        assertEquals(Destination.DASHBOARD, Destination.fromRoute("nope"))
        assertEquals(Destination.DASHBOARD, Destination.fromRoute(null))
    }

    @Test
    fun railStartsAtTheBreakpoint() {
        assertFalse(usesRail(599.9f))
        assertTrue(usesRail(600f))
    }
}
