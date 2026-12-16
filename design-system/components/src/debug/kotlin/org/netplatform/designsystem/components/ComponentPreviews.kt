package org.netplatform.designsystem.components


import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import org.netplatform.designsystem.theme.NetworkPlatformTheme
import org.netplatform.designsystem.theme.Spacing

// Preview-only sample text. This source set is not part of release builds.
@Preview(name = "Light")
@Preview(name = "Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Large font", fontScale = 2f)
@Composable
private fun ComponentGalleryPreview() {
    NetworkPlatformTheme(darkTheme = isSystemInDarkTheme()) {
        Surface {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.medium)) {
                StatusCard("Sample title", "Sample warning", StatusTone.WARNING, detail = "Sample detail")
                ProtocolCard("Sample engine", "Sample inactive", StatusTone.INACTIVE)
                ApplicationCard("Sample app", "com.example.sample", "Sample category")
                MetricCard("Sample metric", value = null, unavailableText = "Not measured")
                ScannerResultCard("sample.invalid", "Sample failure", StatusTone.FAILURE, "Sample", "Sample")
                RuleCard("Sample rule", "Sample summary", "Sample priority")
                ConnectionTimeline(listOf(TimelineEvent("00:00", "Sample event", StatusTone.INACTIVE)))
                TrafficChart(listOf(1f, 3f, 2f, 5f), "Sample chart", "No samples")
            }
        }
    }
}
