package org.netplatform.feature.applications

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.netplatform.designsystem.components.EmptyState
import org.netplatform.designsystem.components.ScreenColumn

@Composable
fun ApplicationsScreen() {
    ScreenColumn(stringResource(R.string.applications_title)) {
        EmptyState(
            stringResource(R.string.applications_empty),
            stringResource(R.string.applications_empty_detail),
        )
    }
}
