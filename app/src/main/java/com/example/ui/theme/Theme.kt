package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = FernGreen,
    onPrimary = Color.White,
    primaryContainer = FernMintContainer,
    onPrimaryContainer = OnFernMintContainer,
    secondary = AmberEstimate,
    onSecondary = Color.White,
    secondaryContainer = AmberEstimateBg,
    onSecondaryContainer = Color(0xFF78350F),
    background = WarmCanvas,
    onBackground = Color(0xFF141E18),
    surface = ElevatedWhite,
    onSurface = Color(0xFF141E18),
    surfaceVariant = SoftStoneSurface,
    onSurfaceVariant = Color(0xFF4B5B51),
    outline = CrispOutline,
    outlineVariant = Color(0xFFE5EAE0),
    error = ErrorRed,
    errorContainer = ErrorContainer
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF6CD698),
    onPrimary = Color(0xFF052E16),
    primaryContainer = FernGreenDark,
    onPrimaryContainer = Color(0xFFD8F0E1),
    secondary = AmberEstimateDarkText,
    onSecondary = Color(0xFF2E1802),
    secondaryContainer = AmberEstimateDarkBg,
    onSecondaryContainer = AmberEstimateDarkText,
    background = DarkSlateCanvas,
    onBackground = Color(0xFFE9F0EB),
    surface = DarkCardSurface,
    onSurface = Color(0xFFE9F0EB),
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = Color(0xFFAFC0B5),
    outline = DarkOutline,
    outlineVariant = Color(0xFF28362F),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A)
)

val KiwiBasketShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun KiwiBasketTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = KiwiBasketTypography,
        shapes = KiwiBasketShapes,
        content = content
    )
}
