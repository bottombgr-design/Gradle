package org.netplatform.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.netplatform.android.navigation.Destination
import org.netplatform.android.navigation.navItemTag
import org.netplatform.core.monitoring.Attribution
import org.netplatform.core.monitoring.FlowRecord
import org.netplatform.core.monitoring.FlowResult
import org.netplatform.core.monitoring.RuleKind
import org.netplatform.feature.traffic.TrafficTags

/** Monitoring is off by default, can be turned on and off, shows confidence, and deleting really deletes. */
@RunWith(AndroidJUnit4::class)
class TrafficScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val container get() = (compose.activity.application as NetworkPlatformApplication).container

    @After fun reset() {
        container.trafficController.setEnabled(false)
        container.trafficStore.awaitIdle()
        container.trafficStore.deleteAll()
    }

    private fun openTraffic() {
        compose.waitUntil(5_000) { compose.onAllNodesWithTagCount(navItemTag(Destination.MORE)) > 0 }
        compose.onNodeWithTag(navItemTag(Destination.MORE)).performClick()
        compose.onNodeWithTag(navItemTag(Destination.TRAFFIC)).performClick()
    }

    @Test fun offByDefaultAndTheSwitchTurnsTheMonitorOnAndOff() {
        container.trafficController.setEnabled(false)
        openTraffic()
        compose.onNodeWithText("Recording is off").assertIsDisplayed()
        assertFalse(container.flowMonitor.stats().enabled)
        compose.onNodeWithTag(TrafficTags.SWITCH).performClick()
        compose.waitUntil(5_000) { container.flowMonitor.stats().enabled }
        compose.onNodeWithTag(TrafficTags.SWITCH).performClick()
        compose.waitUntil(5_000) { !container.flowMonitor.stats().enabled }
        assertEquals(0, container.flowMonitor.stats().activeFlows)
    }

    @Test fun storedRecordsShowTheirConfidenceAndDeleteRemovesThem() {
        container.trafficStore.addFlow(
            FlowRecord(17, "203.0.113.7", 9, null, Attribution.UNKNOWN, null, System.currentTimeMillis() - 5, System.currentTimeMillis(), 10, 20, 1, 1, "wireguard", RuleKind.DESTINATION, FlowResult.FORWARDED),
        )
        container.trafficStore.awaitIdle()
        container.trafficController.setEnabled(true)
        openTraffic()
        compose.onNodeWithText("History").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTagCount(TrafficTags.ROW) > 0
        }
        compose.onNodeWithText("App unknown").assertIsDisplayed()
        compose.onNodeWithText("Unknown app → 203.0.113.7:9").assertIsDisplayed()

        compose.onNodeWithTag(TrafficTags.DELETE).performScrollTo().performClick()
        compose.onNodeWithTag(TrafficTags.DELETE_CONFIRM).performClick()
        compose.waitUntil(10_000) { container.trafficStore.flowCount() == 0 }
        assertTrue(compose.onAllNodesWithTagCount(TrafficTags.ROW) == 0)
    }

    private fun appOps(mode: String) {
        val automation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
        android.os.ParcelFileDescriptor.AutoCloseInputStream(
            automation.executeShellCommand("appops set ${compose.activity.packageName} GET_USAGE_STATS $mode"),
        ).use { it.readBytes() }
    }

    @Test fun usageTabIsLabelledAggregatedAndAsksForAccessUntilItIsGranted() {
        appOps("deny")
        try {
            openTraffic()
            compose.onNodeWithTag(TrafficTags.TAB_PREFIX + 5).performScrollTo().performClick()
            compose.onNodeWithText("Aggregated statistics, not live traffic").performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag(TrafficTags.USAGE_SETTINGS).performScrollTo().assertIsDisplayed()

            appOps("allow")
            compose.onNodeWithText("Refresh").performScrollTo().performClick()
            compose.waitUntil(15_000) {
                compose.onAllNodesWithTagCount(TrafficTags.USAGE_SETTINGS) == 0
            }
            compose.onNodeWithText("Aggregated statistics, not live traffic").performScrollTo().assertIsDisplayed()
        } finally {
            appOps("default")
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTagCount(tag: String) =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().size
}
