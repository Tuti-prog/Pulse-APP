package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val PulsoDarkColorScheme = darkColorScheme(
    primary = EmeraldPulse,
    onPrimary = ObsidianBackground,
    primaryContainer = EmeraldDeep,
    onPrimaryContainer = EmeraldPulse,
    secondary = SkyCalendar,
    onSecondary = ObsidianBackground,
    secondaryContainer = SkyDeep,
    onSecondaryContainer = SkyCalendar,
    tertiary = AmberWarm,
    onTertiary = ObsidianBackground,
    tertiaryContainer = AmberDeep,
    onTertiaryContainer = AmberWarm,
    error = CoralAlert,
    onError = ObsidianBackground,
    errorContainer = CoralDeep,
    onErrorContainer = CoralAlert,
    background = ObsidianBackground,
    onBackground = TextPrimary,
    surface = NocturneSurface,
    onSurface = TextPrimary,
    surfaceVariant = ElevatedSlate,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = NocturneSurface,
    surfaceContainer = ElevatedSlate,
    surfaceContainerHigh = HighSlate,
    outline = HairlineBorder,
    outlineVariant = HairlineBorder,
)

private val PulsoShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun PulsoTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = PulsoDarkColorScheme,
        typography = PulsoTypography,
        shapes = PulsoShapes,
        content = content,
    )
}
