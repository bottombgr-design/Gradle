package org.netplatform.android

import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.netplatform.android.navigation.AppShell
import org.netplatform.android.navigation.Destination
import org.netplatform.android.navigation.NAV_BAR_TAG
import org.netplatform.android.navigation.NAV_RAIL_TAG

@RunWith(AndroidJUnit4::class)
class AdaptiveLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun phoneWidthUsesBottomBar() = assertNavigation(width = 360, expected = NAV_BAR_TAG, absent = NAV_RAIL_TAG)

    @Test
    fun tabletWidthUsesRail() = assertNavigation(width = 900, expected = NAV_RAIL_TAG, absent = NAV_BAR_TAG)

    private fun assertNavigation(width: Int, expected: String, absent: String) {
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(width.dp, 800.dp)),
            ) {
                AppShell(current = Destination.DASHBOARD, onSelect = {}) {}
            }
        }
        compose.onNodeWithTag(expected).assertExists()
        compose.onNodeWithTag(absent).assertDoesNotExist()
    }
}
