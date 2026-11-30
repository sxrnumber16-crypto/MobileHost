package com.mobilehost.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * MobileHost theme — design tokens from [MHColors] mapped onto the
 * Material3 dark scheme (the design system is dark-first, Dark Mode
 * OLED), one shared shape scale, one type scale.
 */
private val DarkColors = darkColorScheme(
    primary = MHColors.Primary,
    onPrimary = MHColors.OnPrimary,
    primaryContainer = MHColors.SurfaceVariant,
    onPrimaryContainer = MHColors.TextPrimary,
    secondary = MHColors.Warning,
    onSecondary = Color(0xFF2A1A00),
    secondaryContainer = MHColors.SurfaceVariant,
    onSecondaryContainer = MHColors.TextPrimary,
    tertiary = MHColors.Success,
    onTertiary = Color(0xFF05240F),
    background = MHColors.Background,
    onBackground = MHColors.TextPrimary,
    surface = MHColors.Surface,
    onSurface = MHColors.TextPrimary,
    surfaceVariant = MHColors.SurfaceVariant,
    onSurfaceVariant = MHColors.TextMuted,
    error = MHColors.Error,
    onError = Color.White,
    outline = MHColors.Border,
    outlineVariant = MHColors.Border,
    surfaceTint = MHColors.Surface
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0F766E),
    onPrimary = Color.White,
    secondary = MHColors.Warning,
    background = Color(0xFFF6F8FB),
    onBackground = Color(0xFF0B1220),
    surface = Color.White,
    onSurface = Color(0xFF0B1220),
    surfaceVariant = Color(0xFFE3EAF3),
    onSurfaceVariant = Color(0xFF44546E),
    error = MHColors.Error
)

/** One radius scale everywhere: 8 / 12 / 16 / 16 / 24. */
val MobileHostShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun MobileHostTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = MobileHostTypography,
        shapes = MobileHostShapes,
        content = content
    )
}
