package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ApexDarkColorScheme = darkColorScheme(
    primary = ApexBlue,
    onPrimary = ApexTextPrimary,
    primaryContainer = ApexBlueSoft,
    onPrimaryContainer = ApexBlueBright,
    secondary = ApexBull,
    onSecondary = ApexBgVoid,
    secondaryContainer = ApexBullSoft,
    onSecondaryContainer = ApexBull,
    tertiary = ApexAmber,
    onTertiary = ApexBgVoid,
    tertiaryContainer = ApexAmberSoft,
    onTertiaryContainer = ApexAmber,
    background = ApexBgVoid,
    onBackground = ApexTextPrimary,
    surface = ApexSurface,
    onSurface = ApexTextPrimary,
    surfaceVariant = ApexSurfaceHigh,
    onSurfaceVariant = ApexTextSecondary,
    outline = ApexBorder,
    outlineVariant = ApexBorderStrong,
    error = ApexBear,
    onError = ApexTextPrimary,
    errorContainer = ApexBearSoft,
    onErrorContainer = ApexBear
)

val ApexShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp)
)

@Composable
fun ApexTraderTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ApexDarkColorScheme,
        typography = ApexTypography,
        shapes = ApexShapes,
        content = content
    )
}
