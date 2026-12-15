package org.netplatform.designsystem.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Baseline palette: neutral light surfaces, graphite/navy dark surfaces,
// blue primary, violet secondary. State colours are in StatusColors.kt.
internal val LightColors = lightColorScheme(
    primary = Color(0xFF1F5FBF),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD8E5FF),
    onPrimaryContainer = Color(0xFF001B44),
    secondary = Color(0xFF665A9E),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF8F9FB),
    onBackground = Color(0xFF191C20),
    surface = Color(0xFFF8F9FB),
    onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFE2E5EC),
    onSurfaceVariant = Color(0xFF43474F),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEEF1F6),
    surfaceContainerHigh = Color(0xFFE8EBF1),
    surfaceContainerHighest = Color(0xFFE2E5EC),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFA9C7FF),
    onPrimary = Color(0xFF002F68),
    primaryContainer = Color(0xFF0B468F),
    onPrimaryContainer = Color(0xFFD8E5FF),
    secondary = Color(0xFFCFC1FF),
    onSecondary = Color(0xFF362B6D),
    background = Color(0xFF10141C),
    onBackground = Color(0xFFE1E3EA),
    surface = Color(0xFF10141C),
    onSurface = Color(0xFFE1E3EA),
    surfaceVariant = Color(0xFF2A303C),
    onSurfaceVariant = Color(0xFFC3C7D1),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    surfaceContainerLow = Color(0xFF171C26),
    surfaceContainer = Color(0xFF1B212C),
    surfaceContainerHigh = Color(0xFF222835),
    surfaceContainerHighest = Color(0xFF2A303C),
)
