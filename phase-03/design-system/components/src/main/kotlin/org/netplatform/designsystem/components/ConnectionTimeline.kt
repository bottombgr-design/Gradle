package org.netplatform.designsystem.components


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.netplatform.designsystem.theme.Spacing

data class TimelineEvent(val time: String, val description: String, val tone: StatusTone)

/** Events in the order supplied. */
@Composable
fun ConnectionTimeline(events: List<TimelineEvent>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.medium)) {
        events.forEach { event ->
            Column {
                Text(event.time, style = MaterialTheme.typography.labelMedium)
                StatusLabel(event.description, event.tone)
            }
        }
    }
}
