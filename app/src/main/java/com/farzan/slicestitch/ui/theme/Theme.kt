package com.farzan.slicestitch.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// The app is intentionally always dark — it's an image editing surface.
private val DarkColors = darkColorScheme(
    primary = Color(0xFF9DB2FF),
    onPrimary = Color(0xFF0A1B45),
    primaryContainer = Color(0xFF28396E),
    onPrimaryContainer = Color(0xFFDCE3FF),
    secondary = Color(0xFFBFC9E8),
    onSecondary = Color(0xFF29324A),
    tertiary = Color(0xFFE2B9DB),
    onTertiary = Color(0xFF43273F),
    background = Color(0xFF0E1116),
    onBackground = Color(0xFFE3E6EC),
    surface = Color(0xFF141A22),
    onSurface = Color(0xFFE3E6EC),
    surfaceVariant = Color(0xFF1C2430),
    onSurfaceVariant = Color(0xFFBAC3D2),
    outline = Color(0xFF4C566B),
)

@Composable
fun SliceStitchTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, content = content)
}
