package org.netplatform.feature.wireguard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import org.netplatform.core.engineapi.EngineLog
import org.netplatform.core.engineapi.LogEntry
import org.netplatform.engines.wireguard.ConfigIssue
import org.netplatform.engines.wireguard.CorruptReason
import org.netplatform.engines.wireguard.ImportResult
import org.netplatform.engines.wireguard.ProfileSummary
import org.netplatform.engines.wireguard.WireGuardProfileService

/**
 * WireGuard profiles. Typed text is held with plain `remember`, never `rememberSaveable`,
 * so a pasted private key is not written into saved instance state.
 */
@Composable
fun WireGuardScreen(
    service: WireGuardProfileService,
    log: EngineLog,
    backendAvailable: Boolean,
    /** Starts a connection with the stored profile. Returns null when it started, else a message to show. */
    onConnect: suspend (profileId: String) -> String?,
) {
    val scope = rememberCoroutineScope()
    var profiles by remember { mutableStateOf<List<ProfileSummary>?>(null) }
    var name by remember { mutableStateOf("") }
    var config by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<ImportResult?>(null) }
    var entries by remember { mutableStateOf(log.snapshot()) }
    var connectMessage by remember { mutableStateOf<String?>(null) }

    suspend fun reload() {
        profiles = withContext(Dispatchers.IO) { service.list() }
    }
    LaunchedEffect(service) { reload() }

    ScreenColumn(stringResource(R.string.wg_title)) {
        StatusCard(
            title = stringResource(R.string.wg_backend),
            status = stringResource(if (backendAvailable) R.string.wg_backend_ready else R.string.wg_no_backend),
            tone = StatusTone.INACTIVE,
        )
        SectionTitle(stringResource(R.string.wg_profiles))
        connectMessage?.let { StatusLabel(it, StatusTone.FAILURE) }
        val list = profiles
        when {
            list == null -> Text(stringResource(R.string.wg_loading))
            list.isEmpty() -> EmptyState(stringResource(R.string.wg_empty), stringResource(R.string.wg_empty_detail))
            else -> list.forEach { profile ->
                ProfileCard(
                    profile = profile,
                    canConnect = backendAvailable,
                    onConnect = { scope.launch { connectMessage = onConnect(profile.id) } },
                    onDelete = {
                        scope.launch {
                            withContext(Dispatchers.IO) { service.delete(profile.id) }
                            reload()
                        }
                    },
                )
            }
        }
        SettingSection(stringResource(R.string.wg_log)) {
            Text(stringResource(R.string.wg_log_hint))
            if (entries.isEmpty()) {
                Text(stringResource(R.string.wg_log_empty))
            } else {
                entries.takeLast(LOG_ROWS_SHOWN).reversed().forEach { Text(logLine(it)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
                OutlinedButton(
                    onClick = { entries = log.snapshot() },
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                ) { Text(stringResource(R.string.wg_log_refresh)) }
                OutlinedButton(
                    onClick = {
                        log.clear()
                        entries = log.snapshot()
                    },
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                ) { Text(stringResource(R.string.wg_log_clear)) }
            }
        }
        SettingSection(stringResource(R.string.wg_import)) {
            Text(stringResource(R.string.wg_import_hint))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.wg_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = config,
                onValueChange = { config = it },
                label = { Text(stringResource(R.string.wg_config)) },
                minLines = 6,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
            PrimaryButton(
                text = stringResource(R.string.wg_import_action),
                enabled = config.isNotBlank(),
                onClick = {
                    scope.launch {
                        val outcome = withContext(Dispatchers.IO) { service.import(name, config) }
                        result = outcome
                        if (outcome is ImportResult.Imported) {
                            name = ""
                            config = ""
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
private fun ProfileCard(profile: ProfileSummary, canConnect: Boolean, onConnect: () -> Unit, onDelete: () -> Unit) {
    val corrupt = profile.corrupt
    ProtocolCard(
        name = profile.name ?: profile.id,
        status = if (corrupt == null) {
            stringResource(R.string.wg_stored)
        } else {
            stringResource(
                when (corrupt) {
                    CorruptReason.UNREADABLE -> R.string.wg_corrupt_unreadable
                    CorruptReason.DECRYPTION_FAILED -> R.string.wg_corrupt_decrypt
                    CorruptReason.INVALID_CONTENT -> R.string.wg_corrupt_invalid
                },
            )
        },
        tone = if (corrupt == null) StatusTone.INACTIVE else StatusTone.FAILURE,
        detail = if (corrupt == null) stringResource(R.string.wg_peers, profile.peerCount) else null,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
            if (corrupt == null) {
                PrimaryButton(text = stringResource(R.string.wg_connect), enabled = canConnect, onClick = onConnect)
            }
            OutlinedButton(onClick = onDelete, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                Text(stringResource(R.string.wg_delete))
            }
        }
    }
}

@Composable
private fun ImportOutcome(result: ImportResult?) {
    when (result) {
        null -> Unit
        is ImportResult.Imported -> {
            StatusLabel(stringResource(R.string.wg_imported), StatusTone.HEALTHY)
            result.warnings.forEach { StatusLabel(issueText(it), StatusTone.WARNING) }
        }
        is ImportResult.Rejected -> {
            StatusLabel(stringResource(R.string.wg_rejected), StatusTone.FAILURE)
            result.issues.forEach { Text(issueText(it)) }
        }
    }
}

@Composable
private fun issueText(issue: ConfigIssue): String =
    issue.line?.let { stringResource(R.string.wg_line, it, issue.message) } ?: issue.message

private const val LOG_ROWS_SHOWN = 30

@Composable
private fun logLine(entry: LogEntry): String =
    stringResource(R.string.wg_log_line, entry.level.name, entry.message)
