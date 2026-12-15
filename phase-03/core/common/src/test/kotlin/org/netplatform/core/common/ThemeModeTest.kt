package org.netplatform.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeModeTest {
    @Test
    fun systemModeFollowsTheSystem() {
        assertTrue(ThemeMode.SYSTEM.isDark(systemIsDark = true))
        assertFalse(ThemeMode.SYSTEM.isDark(systemIsDark = false))
    }

    @Test
    fun explicitModesIgnoreTheSystem() {
        assertFalse(ThemeMode.LIGHT.isDark(systemIsDark = true))
        assertTrue(ThemeMode.DARK.isDark(systemIsDark = false))
    }

    @Test
    fun storageValuesRoundTrip() {
        ThemeMode.entries.forEach {
            assertEquals(it, ThemeMode.fromStorageValue(it.storageValue))
        }
    }

    @Test
    fun storageValuesAreStable() {
        assertEquals(listOf("system", "light", "dark"), ThemeMode.entries.map { it.storageValue })
    }

    @Test
    fun missingOrUnknownValuesFallBackToSystem() {
        listOf(null, "", "DARK", "sepia").forEach {
            assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStorageValue(it))
        }
    }
}
