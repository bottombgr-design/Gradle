package org.netplatform.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.netplatform.android.navigation.Destination
import org.netplatform.android.navigation.navItemTag
import org.netplatform.core.common.ThemeMode
import org.netplatform.feature.settings.themeOptionTag

@RunWith(AndroidJUnit4::class)
class ThemeSelectionTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun appLaunchesWithAllThemeOptions() {
        openSettings()
        ThemeMode.entries.forEach {
            waitForOption(it)
            compose.onNodeWithTag(themeOptionTag(it)).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun selectedThemeSurvivesActivityRecreation() {
        openSettings()
        listOf(ThemeMode.DARK, ThemeMode.LIGHT, ThemeMode.SYSTEM).forEach { mode ->
            waitForOption(mode)
            compose.onNodeWithTag(themeOptionTag(mode)).performScrollTo().performClick()
            compose.activityRule.scenario.recreate()
            waitForOption(mode)
            compose.onNodeWithTag(themeOptionTag(mode)).assertIsSelected()
        }
    }

    private fun openSettings() {
        waitForTag(navItemTag(Destination.MORE))
        compose.onNodeWithTag(navItemTag(Destination.MORE)).performClick()
        compose.onNodeWithTag(navItemTag(Destination.SETTINGS)).performClick()
    }

    private fun waitForOption(mode: ThemeMode) = waitForTag(themeOptionTag(mode))

    // The screen appears only after the stored preference has been read.
    private fun waitForTag(tag: String) {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
