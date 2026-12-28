package com.example.soundofsport.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val SpotifyDarkColorScheme = darkColorScheme(
    primary = SpotifyGreen,
    onPrimary = Color.Black,
    primaryContainer = SpotifyGreenDark,
    onPrimaryContainer = SpotifyGreenBright,
    secondary = ZoneFlowOrange,
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF3A2608),
    onSecondaryContainer = Color(0xFFFFCA7A),
    tertiary = ZoneDropRed,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF441210),
    onTertiaryContainer = Color(0xFFFFB4AB),
    background = SpotifyBlack,
    onBackground = SpotifyTextPrimary,
    surface = SpotifySurface,
    onSurface = SpotifyTextPrimary,
    surfaceVariant = SpotifyCard,
    onSurfaceVariant = SpotifyTextSecondary,
    surfaceContainerLowest = Color(0xFF0B0B0B),
    surfaceContainerLow = SpotifySurface,
    surfaceContainer = SpotifyCard,
    surfaceContainerHigh = SpotifyCardElevated,
    surfaceContainerHighest = Color(0xFF323232),
    outline = SpotifyOutline,
    outlineVariant = Color(0xFF282828),
    error = PhaseErrorRed,
    onError = Color.White,
    errorContainer = Color(0xFF471313),
    onErrorContainer = Color(0xFFFFB4AB),
)

@Composable
fun SoundOfSportTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = SpotifyDarkColorScheme,
        typography = Typography,
        content = content,
    )
}
