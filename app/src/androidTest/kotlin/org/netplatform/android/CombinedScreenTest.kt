package org.netplatform.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.netplatform.android.navigation.Destination
import org.netplatform.android.navigation.navItemTag
import org.netplatform.core.common.VpnState
import org.netplatform.core.vpnservice.VpnRuntime
import org.netplatform.engines.wireguard.ImportResult
import org.netplatform.engines.xray.XrayImportResult
import org.netplatform.feature.combined.CombinedTags

/** The two-engine screen on a device: choosing profiles, and the checks done before anything starts. */
@RunWith(AndroidJUnit4::class)
class CombinedScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val wgName = "UI test WireGuard"
    private val xrName = "UI test Xray"

    private val container
        get() = (compose.activity.application as NetworkPlatformApplication).container

    @Before
    fun storeProfiles() {
        // Fixed example keys; no tunnel is started with them.
        val config = """
            [Interface]
            PrivateKey = yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk=
            Address = 10.0.0.2/32

            [Peer]
            PublicKey = xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=
            Endpoint = 203.0.113.5:51820
            AllowedIPs = 10.0.0.0/24
        """.trimIndent()
        assertTrue(container.wireGuardProfileService.import(wgName, config) is ImportResult.Imported)
        val link = "vless://11111111-2222-3333-4444-555555555555@127.0.0.1:443?security=tls&sni=example.org"
        assertTrue(container.xrayProfileService.import(xrName, link) is XrayImportResult.Imported)

        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag(navItemTag(Destination.ENGINES))).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(navItemTag(Destination.ENGINES)).performClick()
        compose.onNodeWithText("Set up").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag(CombinedTags.CONNECT)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @After
    fun cleanUp() {
        container.wireGuardProfileService.list().filter { it.name == wgName }.forEach { container.wireGuardProfileService.delete(it.id) }
        container.xrayProfileService.list().filter { it.name == xrName }.forEach { container.xrayProfileService.delete(it.id) }
    }

    private fun waitForName(name: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(name)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun choose(name: String) {
        waitForName(name)
        compose.onNodeWithText(name).performScrollTo().performClick()
    }

    private fun connectWith(routes: String) {
        compose.onNodeWithTag(CombinedTags.ROUTES).performScrollTo().performTextClearance()
        compose.onNodeWithTag(CombinedTags.ROUTES).performTextInput(routes)
        compose.onNodeWithTag(CombinedTags.CONNECT).performScrollTo().performClick()
    }

    @Test
    fun connectNeedsOneProfileOfEachKind() {
        waitForName(wgName)
        waitForName(xrName)
        compose.onNodeWithTag(CombinedTags.CONNECT).performScrollTo().assertIsNotEnabled()
        choose(wgName)
        compose.onNodeWithTag(CombinedTags.CONNECT).performScrollTo().assertIsNotEnabled()
        choose(xrName)
        compose.onNodeWithTag(CombinedTags.CONNECT).performScrollTo().assertIsEnabled()
    }

    @Test
    fun overlappingOrBadOrWideDestinationsAreRefusedBeforeAnythingStarts() {
        choose(wgName)
        choose(xrName)

        // The same range as WireGuard's allowed addresses: two engines for one range.
        connectWith("10.0.0.0/24")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("same destination range", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(VpnState.STOPPED, VpnRuntime.status.value.state)

        connectWith("example.org")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("not a valid address", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(VpnState.STOPPED, VpnRuntime.status.value.state)

        connectWith("0.0.0.0/0")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("kill switch", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(CombinedTags.MESSAGE).assertIsDisplayed()
        assertEquals(VpnState.STOPPED, VpnRuntime.status.value.state)
    }
}
