package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val StudioDarkColorScheme = darkColorScheme(
    primary = BurnishedGold,
    onPrimary = ObsidianBlack,
    primaryContainer = WarmGoldContainer,
    onPrimaryContainer = LuminousAmber,
    secondary = ArchivalTeal,
    onSecondary = ObsidianBlack,
    secondaryContainer = DeepTealContainer,
    onSecondaryContainer = ArchivalTeal,
    tertiary = DisputedAmber,
    onTertiary = ObsidianBlack,
    tertiaryContainer = DisputedContainer,
    onTertiaryContainer = DisputedAmber,
    background = ObsidianBlack,
    onBackground = ParchmentWhite,
    surface = StudioCharcoal,
    onSurface = ParchmentWhite,
    surfaceVariant = CinemaSurface,
    onSurfaceVariant = ArchivalStone,
    surfaceContainerLowest = ObsidianBlack,
    surfaceContainerLow = StudioCharcoal,
    surfaceContainer = CinemaSurface,
    surfaceContainerHigh = CinemaSurfaceHigh,
    outline = CinemaOutline,
    outlineVariant = CinemaOutlineSubtle,
    error = DocumentaryCrimson,
    onError = ObsidianBlack,
    errorContainer = CrimsonContainer,
    onErrorContainer = DocumentaryCrimson
)

val StudioShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun UltronDocStudioTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = StudioDarkColorScheme,
        typography = AppTypography,
        shapes = StudioShapes,
        content = content
    )
}
