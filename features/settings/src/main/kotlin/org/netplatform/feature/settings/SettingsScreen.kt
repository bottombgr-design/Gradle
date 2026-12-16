package org.netplatform.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import org.netplatform.core.common.ThemeMode
import org.netplatform.designsystem.components.ScreenColumn
import org.netplatform.designsystem.components.SettingSection
import org.netplatform.designsystem.theme.MinTouchTarget
import org.netplatform.designsystem.theme.Spacing

private val pendingSections = listOf(
    R.string.settings_notifications,
    R.string.settings_privacy,
    R.string.settings_storage,
    R.string.settings_performance,
    R.string.settings_backup,
    R.string.settings_diagnostics,
    R.string.settings_about,
)

@Composable
fun SettingsScreen(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    ScreenColumn(stringResource(R.string.settings_title)) {
        SettingSection(stringResource(R.string.settings_appearance)) {
            Column(Modifier.selectableGroup()) {
                ThemeMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MinTouchTarget)
                            .testTag(themeOptionTag(mode))
                            .selectable(
                                selected = mode == selected,
                                role = Role.RadioButton,
                                onClick = { onSelect(mode) },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
                    ) {
                        RadioButton(selected = mode == selected, onClick = null)
                        Text(stringResource(mode.labelRes()))
                    }
                }
            }
        }
        pendingSections.forEach { section ->
            SettingSection(stringResource(section)) {
                Text(stringResource(R.string.settings_pending))
            }
        }
    }
}

fun themeOptionTag(mode: ThemeMode): String = "theme-option-${mode.storageValue}"

private fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.SYSTEM -> R.string.settings_theme_system
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
}
