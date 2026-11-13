package com.dante.dispensalud.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val DispensaludColorScheme = darkColorScheme(
    primary = DispensaludColors.Primary,
    onPrimary = DispensaludColors.Background,
    primaryContainer = DispensaludColors.PrimaryContainer,
    onPrimaryContainer = DispensaludColors.OnPrimary,
    secondary = DispensaludColors.Primary,
    onSecondary = DispensaludColors.Background,
    secondaryContainer = DispensaludColors.PrimaryContainer,
    onSecondaryContainer = DispensaludColors.OnPrimary,
    tertiary = DispensaludColors.Success,
    onTertiary = DispensaludColors.OnStatus,
    background = DispensaludColors.Background,
    onBackground = DispensaludColors.TextPrimary,
    surface = DispensaludColors.Card,
    onSurface = DispensaludColors.TextPrimary,
    surfaceVariant = DispensaludColors.CardElevated,
    onSurfaceVariant = DispensaludColors.TextSecondary,
    surfaceContainerLowest = DispensaludColors.Background,
    surfaceContainerLow = DispensaludColors.BackgroundGradientEnd,
    surfaceContainer = DispensaludColors.Card,
    surfaceContainerHigh = DispensaludColors.CardElevated,
    surfaceContainerHighest = DispensaludColors.CardElevated,
    outline = DispensaludColors.Border,
    outlineVariant = DispensaludColors.Border,
    error = DispensaludColors.Error,
    onError = DispensaludColors.OnStatus,
    errorContainer = DispensaludColors.Error.copy(alpha = 0.16f),
    onErrorContainer = DispensaludColors.Error,
    inverseSurface = DispensaludColors.TextPrimary,
    inverseOnSurface = DispensaludColors.Background,
    scrim = DispensaludColors.Background,
)

private val DispensaludShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** Tema oscuro fijo de Dispensalud; no usa color dinámico para conservar la identidad visual. */
@Composable
fun DispensaludTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DispensaludColorScheme,
        typography = Typography,
        shapes = DispensaludShapes,
        content = content,
    )
}
