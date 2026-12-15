package org.netplatform.designsystem.theme


import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

internal val AppShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

object Spacing {
    val small = 8.dp
    val medium = 12.dp
    val large = 16.dp
    val screen = 20.dp
}

object Elevation {
    val card = 1.dp
}

/** Minimum size of anything the user can tap. */
val MinTouchTarget = 48.dp
