package org.netplatform.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.netplatform.android.navigation.Destination
import org.netplatform.android.navigation.navItemTag

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun allPrimaryScreensOpen() {
        waitForShell()
        mapOf(
            Destination.ENGINES to "VPN Engines",
            Destination.SCANNER to "Scanner",
            Destination.APPLICATIONS to "Applications",
            Destination.DASHBOARD to "Dashboard",
        ).forEach { (destination, title) ->
            compose.onNodeWithTag(navItemTag(destination)).performClick()
            // The title can also appear in the bar or on a card, so require at least one match.
            check(compose.onAllNodes(hasText(title)).fetchSemanticsNodes().isNotEmpty())
        }
    }

    @Test
    fun screensUnderMoreOpenAndBackReturns() {
        waitForShell()
        listOf(Destination.TRAFFIC, Destination.RULES, Destination.SETTINGS).forEach { destination ->
            compose.onNodeWithTag(navItemTag(Destination.MORE)).performClick()
            compose.onNodeWithTag(navItemTag(destination)).performClick()
            Espresso.pressBack()
            compose.onNodeWithTag(navItemTag(destination)).assertIsDisplayed()
        }
    }

    private fun waitForShell() {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasTestTag(navItemTag(Destination.MORE))).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
