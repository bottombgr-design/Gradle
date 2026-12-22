package org.netplatform.feature.xray

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.netplatform.core.engineapi.EngineLog
import org.netplatform.core.engineapi.LogEntry
import org.netplatform.designsystem.components.EmptyState
import org.netplatform.designsystem.components.PrimaryButton
import org.netplatform.designsystem.components.ProtocolCard
import org.netplatform.designsystem.components.ScreenColumn
import org.netplatform.designsystem.components.SectionTitle
import org.netplatform.designsystem.components.SettingSection
import org.netplatform.designsystem.components.StatusCard
import org.netplatform.designsystem.components.StatusLabel
import org.netplatform.designsystem.components.StatusTone
import org.netplatform.designsystem.theme.MinTouchTarget
import org.netplatform.designsystem.theme.Spacing
import org.netplatform.engines.xray.XrayCorruptReason
import org.netplatform.engines.xray.XrayImportResult
import org.netplatform.engines.xray.XrayIssue
import org.netplatform.engines.xray.XrayProfileService
import org.netplatform.engines.xray.XrayProfileSummary
import org.netplatform.engines.xray.XraySecurity

/** Test tags, so UI tests do not depend on the wording of labels. */
object XrayTags {
    const val NAME = "xray-name"
    const val LINK = "xray-link"
    const val ROUTES = "xray-routes"
    const val IMPORT = "xray-import"
    const val CONNECT = "xray-connect"
    const val DELETE = "xray-delete"
    const val CONNECT_MESSAGE = "xray-connect-message"
}

/**
 * Xray profiles. Typed text is held with plain `remember`, never `rememberSaveable`, so a pasted
 * link (it contains the user id) is not written into saved instance state.
 */
@Composable
fun XrayScreen(
    service: XrayProfileService,
    log: EngineLog,
    backendAvailable: Boolean,
    /**
     * Starts a connection with the stored profile for the typed destinations. Returns null when it
     * started, else a message to show.
     */
    onConnect: suspend (profileId: String, routesText: String) -> String?,
) {
    val scope = rememberCoroutineScope()
    var profiles by remember { mutableStateOf<List<XrayProfileSummary>?>(null) }
    var name by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var routes by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<XrayImportResult?>(null) }
    var entries by remember { mutableStateOf(log.snapshot()) }
    var connectMessage by remember { mutableStateOf<String?>(null) }

    suspend fun reload() {
        profiles = withContext(Dispatchers.IO) { service.list() }
    }
    LaunchedEffect(service) { reload() }

    ScreenColumn(stringResource(R.string.xr_title)) {
        StatusCard(
            title = stringResource(R.string.xr_backend),
            status = stringResource(if (backendAvailable) R.string.xr_backend_ready else R.string.xr_no_backend),
            tone = StatusTone.INACTIVE,
        )
        SettingSection(stringResource(R.string.xr_routes)) {
            Text(stringResource(R.string.xr_routes_hint))
            OutlinedTextField(
                value = routes,
                onValueChange = { routes = it },
                label = { Text(stringResource(R.string.xr_routes_label)) },
                minLines = 2,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().testTag(XrayTags.ROUTES),
            )
        }
        SectionTitle(stringResource(R.string.xr_profiles))
        connectMessage?.let { StatusLabel(it, StatusTone.FAILURE, Modifier.testTag(XrayTags.CONNECT_MESSAGE)) }
        val list = profiles
        when {
            list == null -> Text(stringResource(R.string.xr_loading))
            list.isEmpty() -> EmptyState(stringResource(R.string.xr_empty), stringResource(R.string.xr_empty_detail))
            else -> list.forEach { profile ->
                ProfileCard(
                    profile = profile,
                    canConnect = backendAvailable,
                    onConnect = { scope.launch { connectMessage = onConnect(profile.id, routes) } },
                    onDelete = {
                        scope.launch {
                            withContext(Dispatchers.IO) { service.delete(profile.id) }
                            reload()
                        }
                    },
                )
            }
        }
        SettingSection(stringResource(R.string.xr_log)) {
            Text(stringResource(R.string.xr_log_hint))
            if (entries.isEmpty()) {
                Text(stringResource(R.string.xr_log_empty))
            } else {
                entries.takeLast(LOG_ROWS_SHOWN).reversed().forEach { Text(logLine(it)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
                OutlinedButton(
                    onClick = { entries = log.snapshot() },
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                ) { Text(stringResource(R.string.xr_log_refresh)) }
                OutlinedButton(
                    onClick = {
                        log.clear()
                        entries = log.snapshot()
                    },
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                ) { Text(stringResource(R.string.xr_log_clear)) }
            }
        }
        SettingSection(stringResource(R.string.xr_import)) {
            Text(stringResource(R.string.xr_import_hint))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.xr_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag(XrayTags.NAME),
            )
            OutlinedTextField(
                value = link,
                onValueChange = { link = it },
                label = { Text(stringResource(R.string.xr_link)) },
                minLines = 3,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().testTag(XrayTags.LINK),
            )
            PrimaryButton(
                text = stringResource(R.string.xr_import_action),
                enabled = link.isNotBlank(),
                modifier = Modifier.testTag(XrayTags.IMPORT),
                onClick = {
                    scope.launch {
                        val outcome = withContext(Dispatchers.IO) { service.import(name, link) }
                        result = outcome
                        if (outcome is XrayImportResult.Imported) {
                            name = ""
                            link = ""
                        }
                        reload()
                    }
                },
            )
            ImportOutcome(result)
        }
    }
}

@Composable
private fun ProfileCard(profile: XrayProfileSummary, canConnect: Boolean, onConnect: () -> Unit, onDelete: () -> Unit) {
    val corrupt = profile.corrupt
    ProtocolCard(
        name = profile.name ?: profile.id,
        status = if (corrupt == null) {
            stringResource(R.string.xr_stored)
        } else {
            stringResource(
                when (corrupt) {
                    XrayCorruptReason.UNREADABLE -> R.string.xr_corrupt_unreadable
                    XrayCorruptReason.DECRYPTION_FAILED -> R.string.xr_corrupt_decrypt
                    XrayCorruptReason.INVALID_CONTENT -> R.string.xr_corrupt_invalid
                },
            )
        },
        tone = if (corrupt == null) StatusTone.INACTIVE else StatusTone.FAILURE,
        detail = if (corrupt == null) {
            val security = stringResource(
                when (profile.security) {
                    XraySecurity.TLS -> R.string.xr_security_tls
                    XraySecurity.REALITY -> R.string.xr_security_reality
                    else -> R.string.xr_security_none
                },
            )
            stringResource(R.string.xr_server, profile.host.orEmpty()) + " · " + security
        } else {
            null
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
            if (corrupt == null) {
                PrimaryButton(
                    text = stringResource(R.string.xr_connect),
                    enabled = canConnect,
                    onClick = onConnect,
                    modifier = Modifier.testTag(XrayTags.CONNECT),
                )
            }
            OutlinedButton(
                onClick = onDelete,
                modifier = Modifier.heightIn(min = MinTouchTarget).testTag(XrayTags.DELETE),
            ) { Text(stringResource(R.string.xr_delete)) }
        }
    }
}

@Composable
private fun ImportOutcome(result: XrayImportResult?) {
    when (result) {
        null -> Unit
        is XrayImportResult.Imported -> {
            StatusLabel(stringResource(R.string.xr_imported), StatusTone.HEALTHY)
            result.warnings.forEach { StatusLabel(issueText(it), StatusTone.WARNING) }
        }
        is XrayImportResult.Rejected -> {
            StatusLabel(stringResource(R.string.xr_rejected), StatusTone.FAILURE)
            result.issues.forEach { Text(issueText(it)) }
        }
    }
}

/** Issue messages are written by the parser and never contain the text that was pasted. */
private fun issueText(issue: XrayIssue): String = issue.message

private const val LOG_ROWS_SHOWN = 30

@Composable
private fun logLine(entry: LogEntry): String =
    stringResource(R.string.xr_log_line, entry.level.name, entry.message)
