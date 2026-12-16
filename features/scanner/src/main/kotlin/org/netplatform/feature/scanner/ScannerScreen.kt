package org.netplatform.feature.scanner

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.netplatform.designsystem.components.EmptyState
import org.netplatform.designsystem.components.ScreenColumn
import org.netplatform.designsystem.components.StatusCard
import org.netplatform.designsystem.components.StatusTone

@Composable
fun ScannerScreen() {
    ScreenColumn(stringResource(R.string.scanner_title)) {
        StatusCard(
            title = stringResource(R.string.scanner_state),
            status = stringResource(R.string.scanner_not_available),
            tone = StatusTone.INACTIVE,
        )
        EmptyState(
            stringResource(R.string.scanner_no_results),
            stringResource(R.string.scanner_no_results_detail),
        )
    }
}
