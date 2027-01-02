package com.personal.mbcsfm.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgMidnight = Color(0xFF0B101B)
val BgSurface = Color(0xFF131B2E)
val BgSurfaceElevated = Color(0xFF1A2540)
val BorderSubtle = Color(0xFF263352)
val AccentSky = Color(0xFF38BDF8)
val AccentBlue = Color(0xFF3B82F6)
val OnAirRed = Color(0xFFF43F5E)
val TextPrimary = Color(0xFFF8FAFC)
val TextSecondary = Color(0xFF94A3B8)
val TextMuted = Color(0xFF64748B)

private val RadioDarkColors = darkColorScheme(
    primary = AccentSky,
    onPrimary = Color(0xFF06131F),
    secondary = AccentBlue,
    onSecondary = Color.White,
    background = BgMidnight,
    onBackground = TextPrimary,
    surface = BgSurface,
    onSurface = TextPrimary,
    surfaceVariant = BgSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    error = OnAirRed,
    onError = Color.White,
    outline = BorderSubtle
)

@Composable
fun MbcRadioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RadioDarkColors,
        content = content
    )
}
