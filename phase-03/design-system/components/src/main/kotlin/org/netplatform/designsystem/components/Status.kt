package org.netplatform.designsystem.components


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import org.netplatform.designsystem.theme.LocalStatusColors
import org.netplatform.designsystem.theme.Spacing

/** Use [HEALTHY] only for a state that has been verified at run time. */
enum class StatusTone { HEALTHY, WARNING, FAILURE, INACTIVE }

/** A state shown as icon and text together, so that colour is never the only cue. */
@Composable
fun StatusLabel(text: String, tone: StatusTone, modifier: Modifier = Modifier) {
    val colors = LocalStatusColors.current
    val (color, icon) = when (tone) {
        StatusTone.HEALTHY -> colors.healthy to R.drawable.ic_check
        StatusTone.WARNING -> colors.warning to R.drawable.ic_warning
        StatusTone.FAILURE -> colors.failure to R.drawable.ic_error
        StatusTone.INACTIVE -> colors.inactive to R.drawable.ic_inactive
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Text(text, color = color, style = MaterialTheme.typography.labelLarge)
    }
}
