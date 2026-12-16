package dev.jellyremote.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// See DESIGN.md: neutral surfaces, and the icon's coral as the one accent. Secondary and tertiary
// are neutral grays, so Material components that reach for them stay quiet.
private val Coral = Color(0xFFFF8FA3)
private val CoralDeep = Color(0xFFB23A55)

internal val DarkColors = darkColorScheme(
    primary = Coral,
    onPrimary = Color(0xFF4A0B1C),
    primaryContainer = Color(0xFF5C2333),
    onPrimaryContainer = Color(0xFFFFD9DF),
    inversePrimary = CoralDeep,
    secondary = Color(0xFFC6C6CC),
    onSecondary = Color(0xFF2E2E31),
    secondaryContainer = Color(0xFF2E2E31),
    onSecondaryContainer = Color(0xFFECECEE),
    tertiary = Color(0xFFC6C6CC),
    onTertiary = Color(0xFF2E2E31),
    tertiaryContainer = Color(0xFF2E2E31),
    onTertiaryContainer = Color(0xFFECECEE),
    background = Color(0xFF121212),
    onBackground = Color(0xFFECECEE),
    surface = Color(0xFF121212),
    onSurface = Color(0xFFECECEE),
    surfaceVariant = Color(0xFF2E2E31),
    onSurfaceVariant = Color(0xFFB4B4BA),
    surfaceTint = Color(0xFF121212),
    inverseSurface = Color(0xFFECECEE),
    inverseOnSurface = Color(0xFF2E2E31),
    outline = Color(0xFF8E8E94),
    outlineVariant = Color(0xFF38383C),
    surfaceBright = Color(0xFF38383B),
    surfaceDim = Color(0xFF121212),
    surfaceContainerLowest = Color(0xFF0C0C0C),
    surfaceContainerLow = Color(0xFF1A1A1B),
    surfaceContainer = Color(0xFF1C1C1E),
    surfaceContainerHigh = Color(0xFF242426),
    surfaceContainerHighest = Color(0xFF2E2E31),
)

internal val LightColors = lightColorScheme(
    primary = CoralDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9DF),
    onPrimaryContainer = Color(0xFF3F0016),
    inversePrimary = Coral,
    secondary = Color(0xFF55555C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8E8EB),
    onSecondaryContainer = Color(0xFF1B1B1D),
    tertiary = Color(0xFF55555C),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE8E8EB),
    onTertiaryContainer = Color(0xFF1B1B1D),
    background = Color(0xFFFAFAFA),
    onBackground = Color(0xFF1B1B1D),
    surface = Color(0xFFFAFAFA),
    onSurface = Color(0xFF1B1B1D),
    surfaceVariant = Color(0xFFE8E8EB),
    onSurfaceVariant = Color(0xFF55555C),
    surfaceTint = Color(0xFFFAFAFA),
    inverseSurface = Color(0xFF2E2E31),
    inverseOnSurface = Color(0xFFF2F2F4),
    outline = Color(0xFF7A7A80),
    outlineVariant = Color(0xFFDCDCE0),
    surfaceBright = Color(0xFFFAFAFA),
    surfaceDim = Color(0xFFDCDCE0),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5F5F7),
    surfaceContainer = Color(0xFFF2F2F4),
    surfaceContainerHigh = Color(0xFFECECEF),
    surfaceContainerHighest = Color(0xFFE8E8EB),
)

/** Jelly Remote's own colors, from its icon, in light or dark to match the phone. */
@Composable
fun JellyRemoteTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, content = content)
}
