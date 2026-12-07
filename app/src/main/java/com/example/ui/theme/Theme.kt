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
    background = ElizaObsidian,
    onBackground = ElizaTextPrimary,
    surface = ElizaSurface,
    onSurface = ElizaTextPrimary,
    surfaceVariant = ElizaSurfaceHigh,
    onSurfaceVariant = ElizaTextSecondary,
    outline = ElizaSurfaceBorder,
    outlineVariant = ElizaSurfaceBorder,
    error = ElizaError,
    onError = ElizaObsidian,
    errorContainer = ElizaErrorContainer,
    onErrorContainer = ElizaError
)

private val ElizaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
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
