package org.netplatform.designsystem.theme


import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Semantic state colours. [healthy] is for verified states only.
 * Always pair a colour with an icon or text; colour must not carry meaning alone.
 */
data class StatusColors(
    val healthy: Color,
    val warning: Color,
    val failure: Color,
    val inactive: Color,
)

internal val LightStatusColors = StatusColors(
    healthy = Color(0xFF1B6E3C),
    warning = Color(0xFF855300),
    failure = Color(0xFFB3261E),
    inactive = Color(0xFF5A5F69),
)

internal val DarkStatusColors = StatusColors(
    healthy = Color(0xFF7FDBA0),
    warning = Color(0xFFFFC266),
    failure = Color(0xFFFFB4AB),
    inactive = Color(0xFFA9AEB9),
)

val LocalStatusColors = staticCompositionLocalOf { LightStatusColors }
