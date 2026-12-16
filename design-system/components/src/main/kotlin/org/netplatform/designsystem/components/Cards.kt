package org.netplatform.designsystem.components


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.netplatform.designsystem.theme.Elevation
import org.netplatform.designsystem.theme.Spacing

@Composable
private fun BaseCard(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = Elevation.card),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.large),
            verticalArrangement = Arrangement.spacedBy(Spacing.small),
            content = content,
        )
    }
}

@Composable
private fun CardTitle(text: String) = Text(text, style = MaterialTheme.typography.titleMedium)

@Composable
private fun Detail(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
fun StatusCard(
    title: String,
    status: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    detail: String? = null,
) = BaseCard(modifier) {
    CardTitle(title)
    StatusLabel(status, tone)
    detail?.let { Detail(it) }
}

@Composable
fun ProtocolCard(
    name: String,
    status: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    detail: String? = null,
    actions: @Composable ColumnScope.() -> Unit = {},
) = BaseCard(modifier) {
    CardTitle(name)
    StatusLabel(status, tone)
    detail?.let { Detail(it) }
    actions()
}

@Composable
fun ApplicationCard(
    name: String,
    packageName: String,
    category: String,
    modifier: Modifier = Modifier,
    actions: @Composable ColumnScope.() -> Unit = {},
) = BaseCard(modifier) {
    CardTitle(name)
    Detail(packageName)
    Detail(category)
    actions()
}

/** A null [value] means "not measured" and is shown as [unavailableText], never as zero. */
@Composable
fun MetricCard(label: String, value: String?, unavailableText: String, modifier: Modifier = Modifier) =
    BaseCard(modifier) {
        Detail(label)
        Text(value ?: unavailableText, style = MaterialTheme.typography.titleLarge)
    }

@Composable
fun ScannerResultCard(
    target: String,
    result: String,
    tone: StatusTone,
    confidence: String,
    testedAt: String,
    modifier: Modifier = Modifier,
) = BaseCard(modifier) {
    CardTitle(target)
    StatusLabel(result, tone)
    Detail(confidence)
    Detail(testedAt)
}

@Composable
fun RuleCard(title: String, summary: String, priority: String, modifier: Modifier = Modifier) =
    BaseCard(modifier) {
        CardTitle(title)
        Detail(summary)
        Detail(priority)
    }

@Composable
fun SettingSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) = BaseCard(modifier) {
    SectionTitle(title)
    content()
}
