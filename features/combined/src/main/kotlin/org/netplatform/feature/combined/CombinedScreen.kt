package org.netplatform.feature.combined

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.netplatform.designsystem.components.PrimaryButton
import org.netplatform.designsystem.components.ScreenColumn
import org.netplatform.designsystem.components.SettingSection
import org.netplatform.designsystem.components.StatusCard
import org.netplatform.designsystem.components.StatusLabel
import org.netplatform.designsystem.components.StatusTone
import org.netplatform.designsystem.theme.MinTouchTarget
import org.netplatform.designsystem.theme.Spacing
import org.netplatform.engines.wireguard.WireGuardProfileService
import org.netplatform.engines.xray.XrayProfileService

object CombinedTags {
    const val ROUTES = "combined-routes"
    const val CONNECT = "combined-connect"
    const val MESSAGE = "combined-message"
}

private data class Choice(val id: String, val name: String)

/**
 * Runs one WireGuard profile and one Xray profile at the same time. Typed text is held with plain
 * `remember`, never `rememberSaveable`.
 */
@Composable
fun CombinedScreen(
    wireGuard: WireGuardProfileService,
    xray: XrayProfileService,
    backendReady: Boolean,
    /** Engines that have failed while the tunnel keeps running: "wireguard", "xray". */
    failedEngines: Set<String>,
    /** Returns null when the connection is being started, else a message to show. */
    onConnect: suspend (wireGuardId: String, xrayId: String, routesText: String) -> String?,
) {
    val scope = rememberCoroutineScope()
    var wgChoices by remember { mutableStateOf<List<Choice>?>(null) }
    var xrChoices by remember { mutableStateOf<List<Choice>?>(null) }
    var wgSelected by remember { mutableStateOf<String?>(null) }
    var xrSelected by remember { mutableStateOf<String?>(null) }
    var routes by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(wireGuard, xray) {
        withContext(Dispatchers.IO) {
            wgChoices = wireGuard.list().mapNotNull { p -> p.name?.let { Choice(p.id, it) } }
            xrChoices = xray.list().mapNotNull { p -> p.name?.let { Choice(p.id, it) } }
        }
    }

    ScreenColumn(stringResource(R.string.cb_title)) {
        Text(stringResource(R.string.cb_intro))
        StatusCard(
            title = stringResource(R.string.cb_title),
            status = stringResource(if (backendReady) R.string.cb_ready else R.string.cb_not_ready),
            tone = StatusTone.INACTIVE,
        )
        if ("wireguard" in failedEngines) StatusLabel(stringResource(R.string.cb_failed_wireguard), StatusTone.FAILURE)
        if ("xray" in failedEngines) StatusLabel(stringResource(R.string.cb_failed_xray), StatusTone.FAILURE)

        SettingSection(stringResource(R.string.cb_wireguard)) {
            Picker(wgChoices, wgSelected, stringResource(R.string.cb_none_wireguard)) { wgSelected = it }
        }
        SettingSection(stringResource(R.string.cb_xray)) {
            Picker(xrChoices, xrSelected, stringResource(R.string.cb_none_xray)) { xrSelected = it }
        }
        SettingSection(stringResource(R.string.cb_routes)) {
            Text(stringResource(R.string.cb_routes_hint))
            OutlinedTextField(
                value = routes,
                onValueChange = { routes = it },
                label = { Text(stringResource(R.string.cb_routes_label)) },
                minLines = 2,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().testTag(CombinedTags.ROUTES),
            )
        }
        message?.let { StatusLabel(it, StatusTone.FAILURE, Modifier.testTag(CombinedTags.MESSAGE)) }
        val wg = wgSelected
        val xr = xrSelected
        if (wg == null || xr == null) Text(stringResource(R.string.cb_pick_both))
        PrimaryButton(
            text = stringResource(R.string.cb_connect),
            enabled = backendReady && wg != null && xr != null,
            modifier = Modifier.testTag(CombinedTags.CONNECT),
            onClick = {
                if (wg != null && xr != null) scope.launch { message = onConnect(wg, xr, routes) }
            },
        )
    }
}

@Composable
private fun Picker(choices: List<Choice>?, selected: String?, emptyText: String, onSelect: (String) -> Unit) {
    when {
        choices == null -> Text(stringResource(R.string.cb_loading))
        choices.isEmpty() -> Text(emptyText)
        else -> choices.forEach { choice ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MinTouchTarget)
                    .selectable(selected = choice.id == selected, onClick = { onSelect(choice.id) }, role = Role.RadioButton),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.small),
            ) {
                RadioButton(selected = choice.id == selected, onClick = null)
                Text(choice.name)
            }
        }
    }
}
