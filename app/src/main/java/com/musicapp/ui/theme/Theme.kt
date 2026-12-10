package com.musicapp.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val AccentColors = listOf(
    SpotifyGreen,
    Color(0xFF509BF5),
    Color(0xFFB49BC8),
    Color(0xFFFF6437),
    Color(0xFFE91429),
    Color(0xFFE1338C),
)

private val SpotifyColors = darkColorScheme(
    primary = SpotifyGreen,
    onPrimary = Color.Black,
    secondary = SpotifyGreen,
    onSecondary = Color.Black,
    tertiary = SpotifyGreen,
    background = SpotifyBlack,
    onBackground = Color.White,
    surface = SpotifySurface,
    onSurface = Color.White,
    surfaceVariant = SpotifyElevated,
    onSurfaceVariant = TextSecondary,
    outline = Color(0xFF404040),
    error = Color(0xFFCF6679),
)

@Composable
fun MusicTheme(accent: Color = SpotifyGreen, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SpotifyColors.copy(primary = accent, secondary = accent, tertiary = accent),
        typography = AppTypography,
        content = content,
    )
}