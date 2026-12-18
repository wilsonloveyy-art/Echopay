package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = OnEmerald,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = OnEmeraldContainer,
    secondary = MintSecondary,
    onSecondary = OnMint,
    secondaryContainer = MintContainer,
    onSecondaryContainer = OnMintContainer,
    tertiary = AmberTertiary,
    onTertiary = OnAmber,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = OnAmberContainer,
    background = AlabasterBg,
    onBackground = CharcoalInk,
    surface = SurfaceWhite,
    onSurface = CharcoalInk,
    surfaceVariant = SageSurface,
    onSurfaceVariant = MutedSlate,
    surfaceContainerLowest = SageSurfaceLowest,
    surfaceContainerLow = SageSurfaceLow,
    surfaceContainer = SageSurface,
    surfaceContainerHigh = SageSurfaceHigh,
    surfaceContainerHighest = SageSurfaceHighest,
    outline = HairlineSage,
    outlineVariant = SoftHairline,
    error = AlertRed,
    errorContainer = AlertRedContainer,
    onErrorContainer = OnAlertRedContainer
)

private val DarkColorScheme = darkColorScheme(
    primary = DarkEmeraldPrimary,
    onPrimary = DarkOnEmerald,
    primaryContainer = DarkEmeraldContainer,
    onPrimaryContainer = DarkOnEmeraldContainer,
    secondary = DarkMintSecondary,
    onSecondary = DarkOnMint,
    secondaryContainer = DarkMintContainer,
    onSecondaryContainer = DarkOnMintContainer,
    tertiary = DarkAmberTertiary,
    onTertiary = DarkOnAmber,
    tertiaryContainer = DarkAmberContainer,
    onTertiaryContainer = DarkOnAmberContainer,
    background = ObsidianBg,
    onBackground = CrispOffWhite,
    surface = DarkSurfaceLow,
    onSurface = CrispOffWhite,
    surfaceVariant = DarkSurface,
    onSurfaceVariant = DarkMutedText,
    surfaceContainerLowest = DarkSurfaceLowest,
    surfaceContainerLow = DarkSurfaceLow,
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = DarkSurfaceHigh,
    surfaceContainerHighest = DarkSurfaceHighest,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant
)

val EchoPayShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun EchoPayTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = EchoPayTypography,
        shapes = EchoPayShapes,
        content = content
    )
}
