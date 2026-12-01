package com.rea.contentcam.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFFF59E0B),
    onPrimary = Color(0xFF09090B),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF09090B),
    background = Color(0xFF09090B),
    surface = Color(0xFF111114),
    surfaceVariant = Color(0xFF18181B),
    onBackground = Color(0xFFF4F4F5),
    onSurface = Color(0xFFF4F4F5),
    error = Color(0xFFEF4444)
)

@Composable
fun REAContentCamTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}
