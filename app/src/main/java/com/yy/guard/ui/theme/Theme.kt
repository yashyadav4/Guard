package com.yy.guard.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val GuardColorScheme = darkColorScheme(
    primary = PeachAccent,
    onPrimary = WarmBlack,
    secondary = CoralActive,
    background = WarmBlack,
    onBackground = WarmCream,
    surface = SurfaceCard,
    onSurface = WarmCream,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = MutedSand,
    outline = SubtleBorder
)

@Composable
fun GuardTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = GuardColorScheme,
        typography = Typography,
        content = content
    )
}