package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

private val BoardGameLightColorScheme = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = EmeraldOnPrimary,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = EmeraldOnContainer,
    secondary = GoldSecondary,
    onSecondary = GoldOnSecondary,
    secondaryContainer = GoldContainer,
    onSecondaryContainer = GoldOnContainer,
    tertiary = RoyalBlueTertiary,
    onTertiary = RoyalBlueOnTertiary,
    tertiaryContainer = RoyalBlueContainer,
    onTertiaryContainer = RoyalBlueOnContainer,
    background = BoardCreamBackground,
    onBackground = BoardCreamOnBackground,
    surface = CardIvorySurface,
    onSurface = BoardCreamOnBackground,
    surfaceVariant = FeltSoftSurfaceVariant,
    onSurfaceVariant = InkMuted,
    outline = SubtleOutline,
    error = CrimsonError,
    onError = EmeraldOnPrimary,
    errorContainer = CrimsonContainer,
    onErrorContainer = CrimsonOnContainer
)

private val BoardGameShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun BankirMonopoliTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = BoardGameLightColorScheme,
        typography = AppTypography,
        shapes = BoardGameShapes,
        content = content
    )
}
