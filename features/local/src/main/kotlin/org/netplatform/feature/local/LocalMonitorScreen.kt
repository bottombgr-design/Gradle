package org.netplatform.feature.local

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import org.netplatform.designsystem.components.PrimaryButton
import org.netplatform.designsystem.components.ScreenColumn
import org.netplatform.designsystem.components.SettingSection
import org.netplatform.designsystem.components.StatusLabel
import org.netplatform.designsystem.components.StatusTone

object LocalMonitorTags {
    const val ROUTES = "local-routes"
    const val START = "local-start"
    const val MESSAGE = "local-message"
    const val NOTICE = "local-notice"
}

/**
 * Local Monitor: watch the traffic to chosen destinations without any remote gateway. The screen
 * says plainly that this is not protection. Typed text is held with plain `remember`.
 */
@Composable
fun LocalMonitorScreen(
    /** Returns null when the tunnel is being started, else a message to show. */
    onStart: suspend (routesText: String) -> String?,
) {
    val scope = rememberCoroutineScope()
    var routes by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    ScreenColumn(stringResource(R.string.lm_title)) {
        Text(stringResource(R.string.lm_intro))
        StatusLabel(stringResource(R.string.lm_notice), StatusTone.WARNING, Modifier.testTag(LocalMonitorTags.NOTICE))
        Text(stringResource(R.string.lm_limits))
        SettingSection(stringResource(R.string.lm_routes)) {
            Text(stringResource(R.string.lm_routes_hint))
            OutlinedTextField(
                value = routes,
                onValueChange = { routes = it },
                label = { Text(stringResource(R.string.lm_routes_label)) },
                minLines = 2,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().testTag(LocalMonitorTags.ROUTES),
            )
        }
        message?.let { StatusLabel(it, StatusTone.FAILURE, Modifier.testTag(LocalMonitorTags.MESSAGE)) }
        PrimaryButton(
            text = stringResource(R.string.lm_start),
            modifier = Modifier.testTag(LocalMonitorTags.START),
            onClick = { scope.launch { message = onStart(routes) } },
        )
    }
}
