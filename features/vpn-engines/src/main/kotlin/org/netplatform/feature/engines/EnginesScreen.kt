package org.netplatform.feature.engines

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.netplatform.core.engineapi.EngineAvailability
import org.netplatform.core.engineapi.RegisteredEngine
import org.netplatform.core.engineapi.UnavailableReason
import org.netplatform.designsystem.components.ProtocolCard
import org.netplatform.designsystem.components.ScreenColumn
import org.netplatform.designsystem.components.StatusTone
import org.netplatform.designsystem.theme.MinTouchTarget

// Engines that have a detail screen.
private val screensAvailable = setOf("wireguard", "xray")

// Engine ids and product names in implementation order (spec 2.1). Names are not translated.
private val plannedEngines = listOf(
    "wireguard" to "WireGuard",
    "xray" to "Xray",
    "cisco" to "Cisco",
    "openvpn" to "OpenVPN",
    "amneziawg" to "AmneziaWG",
    "shadowsocks" to "Shadowsocks",
    "hysteria2" to "Hysteria 2",
)

/**
 * One card per planned engine. Registered engines show their real availability. No connect
 * control is offered until an engine can actually connect.
 */
@Composable
fun EnginesScreen(engines: List<RegisteredEngine>, onOpen: (engineId: String) -> Unit) {
    val combinedReady = listOf("wireguard", "xray").all { id ->
        engines.any { it.descriptor.id.value == id && it.availability == EngineAvailability.Available }
    }
    val registered = engines.associateBy { it.descriptor.id.value }
    ScreenColumn(stringResource(R.string.engines_title)) {
        plannedEngines.forEach { (id, name) ->
            val status = when (val availability = registered[id]?.availability) {
                null -> stringResource(R.string.engines_not_included)
                EngineAvailability.Available -> stringResource(R.string.engines_available)
                is EngineAvailability.Unavailable -> stringResource(availability.reason.messageRes())
            }
            ProtocolCard(name = name, status = status, tone = StatusTone.INACTIVE) {
                // Only engines with a detail screen get a button.
                if (id in screensAvailable) {
                    OutlinedButton(onClick = { onOpen(id) }, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                        Text(stringResource(R.string.engines_open))
                    }
                }
            }
        }
        ProtocolCard(
            name = stringResource(R.string.engines_combined),
            status = stringResource(if (combinedReady) R.string.engines_combined_ready else R.string.engines_combined_unavailable),
            tone = StatusTone.INACTIVE,
        ) {
            OutlinedButton(onClick = { onOpen(COMBINED_ID) }, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                Text(stringResource(R.string.engines_combined_open))
            }
        }
        ProtocolCard(
            name = stringResource(R.string.engines_local),
            status = stringResource(R.string.engines_local_note),
            tone = StatusTone.INACTIVE,
        ) {
            OutlinedButton(onClick = { onOpen(LOCAL_ID) }, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                Text(stringResource(R.string.engines_local_open))
            }
        }
    }
}

/** The id passed to `onOpen` for the Local Monitor screen (no remote gateway). */
const val LOCAL_ID = "local"

/** The id passed to `onOpen` for the screen that runs two engines at once. */
const val COMBINED_ID = "combined"

private fun UnavailableReason.messageRes(): Int = when (this) {
    UnavailableReason.NATIVE_BACKEND_NOT_INTEGRATED -> R.string.engines_no_backend
    UnavailableReason.LICENSING_BLOCKED -> R.string.engines_licensing
    UnavailableReason.NOT_IMPLEMENTED -> R.string.engines_not_included
}
