package org.netplatform.feature.rules

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.Text
import org.netplatform.designsystem.components.ScreenColumn
import org.netplatform.designsystem.components.SettingSection

private val sections = listOf(
    R.string.rules_scan,
    R.string.rules_vpn,
    R.string.rules_incoming,
    R.string.rules_outgoing,
    R.string.rules_kill_switch,
)

// Highest precedence first (spec 5.6).
private val precedence = listOf(
    R.string.rules_p1,
    R.string.rules_p2,
    R.string.rules_p3,
    R.string.rules_p4,
    R.string.rules_p5,
    R.string.rules_p6,
    R.string.rules_p7,
)

@Composable
fun RulesScreen() {
    ScreenColumn(stringResource(R.string.rules_title)) {
        Text(stringResource(R.string.rules_notice))
        sections.forEach { section ->
            SettingSection(stringResource(section)) { Text(stringResource(R.string.rules_none)) }
        }
        SettingSection(stringResource(R.string.rules_precedence)) {
            precedence.forEachIndexed { index, rule ->
                Text("${index + 1}. ${stringResource(rule)}")
            }
        }
    }
}
