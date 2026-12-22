package org.netplatform.android

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.not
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
import org.netplatform.feature.xray.XrayTags

/** The Xray screen on a device: import, rejection, delete, and the checks done before a connection starts. */
@RunWith(AndroidJUnit4::class)
class XrayScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val link = "vless://11111111-2222-3333-4444-555555555555@127.0.0.1:443?security=tls&sni=example.org"
    private val profileName = "UI test profile"

    private val service
        get() = (compose.activity.application as NetworkPlatformApplication).container.xrayProfileService

    @Before
    fun openScreen() {
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag(navItemTag(Destination.ENGINES))).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(navItemTag(Destination.ENGINES)).performClick()
        // Cards are in planned order: WireGuard first, Xray second.
        compose.onAllNodes(hasText("Manage profiles"))[1].performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag(XrayTags.LINK)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @After
    fun cleanUp() {
        service.list().filter { it.name == profileName }.forEach { service.delete(it.id) }
    }

    private fun type(tag: String, text: String) {
        compose.onNodeWithTag(tag).performScrollTo().performTextInput(text)
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun importLink() {
        type(XrayTags.NAME, profileName)
        type(XrayTags.LINK, link)
        tap(XrayTags.IMPORT)
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Imported and saved")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aLinkCanBeImportedListedAndDeleted() {
        importLink()
        compose.onNodeWithText(profileName).performScrollTo().assertIsDisplayed()
        assertEquals(listOf(profileName), service.list().mapNotNull { it.name }.filter { it == profileName })
        // The pasted text is cleared after a successful import.
        compose.onNodeWithText("Imported and saved").assertIsDisplayed()
        compose.onNodeWithTag(XrayTags.LINK).assert(hasText(link, substring = true).not())

        tap(XrayTags.DELETE)
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(profileName)).fetchSemanticsNodes().isEmpty() }
        assertTrue(service.list().none { it.name == profileName })
    }

    @Test
    fun aLinkThatIsNotAXrayLinkIsRejectedAndNothingIsStored() {
        val before = service.list().size
        type(XrayTags.LINK, "https://example.org/not-a-profile")
        tap(XrayTags.IMPORT)
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Not imported")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(before, service.list().size)
    }

    @Test
    fun connectRefusesBadOrWideDestinationsBeforeAnythingStarts() {
        importLink()
        type(XrayTags.ROUTES, "example.org")
        tap(XrayTags.CONNECT)
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(XrayTags.CONNECT_MESSAGE)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(XrayTags.CONNECT_MESSAGE).assertIsDisplayed()
        assertEquals(VpnState.STOPPED, VpnRuntime.status.value.state)

        // Replace the text with a range that would take most traffic.
        compose.onNodeWithTag(XrayTags.ROUTES).performScrollTo()
        compose.onNodeWithTag(XrayTags.ROUTES).performTextClearance()
        type(XrayTags.ROUTES, "0.0.0.0/0")
        tap(XrayTags.CONNECT)
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("kill switch", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(VpnState.STOPPED, VpnRuntime.status.value.state)
    }
}
