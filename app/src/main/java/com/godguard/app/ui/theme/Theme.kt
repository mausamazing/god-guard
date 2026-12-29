package com.godguard.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgDark = Color(0xFF0E1116)
val SurfaceDark = Color(0xFF161B22)
val SurfaceElevated = Color(0xFF1F2630)
val AccentTeal = Color(0xFF38BDF8)
val AccentGreen = Color(0xFF34D399)
val AccentAmber = Color(0xFFFBBF24)
val AccentRed = Color(0xFFF87171)
val TextPrimary = Color(0xFFE6EDF3)
val TextSecondary = Color(0xFF8B949E)

private val GodGuardColorScheme = darkColorScheme(
    primary = AccentTeal,
    secondary = AccentGreen,
    tertiary = AccentAmber,
    background = BgDark,
    surface = SurfaceDark,
    surfaceVariant = SurfaceElevated,
    onPrimary = Color(0xFF081018),
    onSecondary = Color(0xFF061510),
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    onSurfaceVariant = TextSecondary,
    error = AccentRed
)

@Composable
fun GodGuardTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GodGuardColorScheme,
        content = content
    )
}
