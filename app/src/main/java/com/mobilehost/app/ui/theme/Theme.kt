package com.mobilehost.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// MobileHost brand: deep navy + signal teal on near-black surfaces.
private val Teal = Color(0xFF2DD4BF)
private val TealDark = Color(0xFF0F766E)
private val Navy = Color(0xFF0B1220)
private val SurfaceDark = Color(0xFF111A2E)
private val SurfaceDarkVariant = Color(0xFF1B2742)
private val Amber = Color(0xFFF59E0B)
private val Red = Color(0xFFEF4444)

private val DarkColors = darkColorScheme(
    primary = Teal,
    onPrimary = Color(0xFF04211C),
    secondary = Amber,
    background = Navy,
    onBackground = Color(0xFFE6EDF7),
    surface = SurfaceDark,
    onSurface = Color(0xFFE6EDF7),
    surfaceVariant = SurfaceDarkVariant,
    onSurfaceVariant = Color(0xFFB7C3D9),
    error = Red
)

private val LightColors = lightColorScheme(
    primary = TealDark,
    onPrimary = Color.White,
    secondary = Amber,
    background = Color(0xFFF6F8FB),
    onBackground = Color(0xFF0B1220),
    surface = Color.White,
    onSurface = Color(0xFF0B1220),
    surfaceVariant = Color(0xFFE3EAF3),
    onSurfaceVariant = Color(0xFF44546E),
    error = Red
)

@Composable
fun MobileHostTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = MobileHostTypography,
        content = content
    )
}
