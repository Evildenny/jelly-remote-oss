package dev.jellyremote.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// The app icon's colors: a coral jellyfish with a mint signal, on deep indigo.
private val Coral = Color(0xFFFF8FA3)
private val CoralDeep = Color(0xFFB23A55)
private val Mint = Color(0xFF7FE3D3)
private val MintDeep = Color(0xFF006B5E)

/** Dark: indigo surfaces like the icon's background, coral for what you press, mint for what's live. */
internal val DarkColors = darkColorScheme(
    primary = Coral,
    onPrimary = Color(0xFF4A0B1C),
    primaryContainer = Color(0xFF6E2238),
    onPrimaryContainer = Color(0xFFFFD9DF),
    inversePrimary = CoralDeep,
    secondary = Mint,
    onSecondary = Color(0xFF00382F),
    // Tonal buttons and slider tracks: indigo, with mint on top.
    secondaryContainer = Color(0xFF34305A),
    onSecondaryContainer = Color(0xFFA6F5E8),
    tertiary = Color(0xFFC9BDFF),
    onTertiary = Color(0xFF2E1F66),
    tertiaryContainer = Color(0xFF453A7E),
    onTertiaryContainer = Color(0xFFE6DEFF),
    background = Color(0xFF110F22),
    onBackground = Color(0xFFE8E4F2),
    surface = Color(0xFF110F22),
    onSurface = Color(0xFFE8E4F2),
    surfaceVariant = Color(0xFF2E2A45),
    onSurfaceVariant = Color(0xFFC3BDD6),
    surfaceTint = Coral,
    inverseSurface = Color(0xFFE8E4F2),
    inverseOnSurface = Color(0xFF2B2840),
    outline = Color(0xFF8C86A3),
    outlineVariant = Color(0xFF3D3858),
    surfaceBright = Color(0xFF37334F),
    surfaceDim = Color(0xFF110F22),
    surfaceContainerLowest = Color(0xFF0C0A1A),
    surfaceContainerLow = Color(0xFF17142B),
    surfaceContainer = Color(0xFF1C1932),
    surfaceContainerHigh = Color(0xFF25213D),
    surfaceContainerHighest = Color(0xFF2F2A49),
)

internal val LightColors = lightColorScheme(
    primary = CoralDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9DF),
    onPrimaryContainer = Color(0xFF3F0016),
    inversePrimary = Coral,
    secondary = MintDeep,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6E0F7),
    onSecondaryContainer = Color(0xFF00504A),
    tertiary = Color(0xFF5D52A0),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE6DEFF),
    onTertiaryContainer = Color(0xFF190B5A),
    background = Color(0xFFFCF8FF),
    onBackground = Color(0xFF1C1A2B),
    surface = Color(0xFFFCF8FF),
    onSurface = Color(0xFF1C1A2B),
    surfaceVariant = Color(0xFFE6E0F2),
    onSurfaceVariant = Color(0xFF48455A),
    surfaceTint = CoralDeep,
    outline = Color(0xFF79758C),
    outlineVariant = Color(0xFFCAC4DA),
    surfaceBright = Color(0xFFFCF8FF),
    surfaceDim = Color(0xFFDDD8E8),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF6F2FD),
    surfaceContainer = Color(0xFFF0ECF8),
    surfaceContainerHigh = Color(0xFFEAE6F3),
    surfaceContainerHighest = Color(0xFFE4E0ED),
)

/** Jelly Remote's own colors, from its icon, in light or dark to match the phone. */
@Composable
fun JellyRemoteTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, content = content)
}
