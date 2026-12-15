package org.netplatform.feature.traffic

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import org.netplatform.designsystem.components.EmptyState
import org.netplatform.designsystem.components.ScreenColumn

private val tabs = listOf(
    R.string.traffic_live,
    R.string.traffic_history,
    R.string.traffic_destinations,
    R.string.traffic_applications,
    R.string.traffic_dns,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrafficScreen() {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    ScreenColumn(stringResource(R.string.traffic_title)) {
        PrimaryScrollableTabRow(selectedTabIndex = selected) {
            tabs.forEachIndexed { index, label ->
                Tab(
                    selected = index == selected,
                    onClick = { selected = index },
                    text = { Text(stringResource(label)) },
                )
            }
        }
        EmptyState(
            stringResource(R.string.traffic_empty),
            stringResource(R.string.traffic_empty_detail),
        )
    }
}
