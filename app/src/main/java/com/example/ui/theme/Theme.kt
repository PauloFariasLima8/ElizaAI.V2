package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ElizaDarkColorScheme = darkColorScheme(
    primary = ElizaCyan,
    onPrimary = ElizaOnCyan,
    primaryContainer = ElizaCyanContainer,
    onPrimaryContainer = ElizaCyan,
    secondary = ElizaViolet,
    onSecondary = ElizaTextPrimary,
    secondaryContainer = ElizaVioletContainer,
    onSecondaryContainer = ElizaTextPrimary,
    tertiary = ElizaMint,
    onTertiary = ElizaOnCyan,
    tertiaryContainer = ElizaMintContainer,
    onTertiaryContainer = ElizaMint,
    background = ElizaObsidian,
    onBackground = ElizaTextPrimary,
    surface = ElizaSurface,
    onSurface = ElizaTextPrimary,
    surfaceVariant = ElizaSurfaceHigh,
    onSurfaceVariant = ElizaTextSecondary,
    surfaceContainer = ElizaSurfaceHigh,
    surfaceContainerHigh = ElizaSurfaceElevated,
    outline = ElizaSurfaceBorder,
    outlineVariant = ElizaSurfaceBorder.copy(alpha = 0.65f),
    error = ElizaError,
    onError = ElizaObsidian,
    errorContainer = ElizaErrorContainer,
    onErrorContainer = ElizaError
)

// Expressive squircle & pill geometry inspired by iOS Liquid Glass + Android M3 Expressive
private val ElizaShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp)
)

@Composable
fun ElizaAITheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ElizaDarkColorScheme,
        typography = ElizaTypography,
        shapes = ElizaShapes,
        content = content
    )
}
