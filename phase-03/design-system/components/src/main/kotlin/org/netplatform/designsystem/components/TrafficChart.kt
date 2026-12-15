package org.netplatform.designsystem.components


import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Line chart of measured samples. [description] is read by screen readers.
 * With fewer than two samples it shows [emptyText] and draws nothing.
 */
@Composable
fun TrafficChart(
    samples: List<Float>,
    description: String,
    emptyText: String,
    modifier: Modifier = Modifier,
) {
    if (samples.size < 2) {
        EmptyState(title = emptyText, message = description, modifier = modifier)
        return
    }
    val color = MaterialTheme.colorScheme.primary
    val points = normalizeSamples(samples)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(120.dp)
            .semantics { contentDescription = description },
    ) {
        val step = size.width / (points.size - 1)
        for (i in 1 until points.size) {
            drawLine(
                color = color,
                start = Offset((i - 1) * step, size.height * (1f - points[i - 1])),
                end = Offset(i * step, size.height * (1f - points[i])),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}
