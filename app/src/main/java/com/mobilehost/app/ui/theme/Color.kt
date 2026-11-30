package com.mobilehost.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * MobileHost design tokens (ui-ux-pro-max design system: Dark Mode
 * OLED, developer tool). Every screen draws from these values via
 * MaterialTheme.colorScheme or — for status semantics — directly
 * from [MHColors]. No raw hex values in feature code.
 */
object MHColors {
    /** App background — deep slate navy. */
    val Background = Color(0xFF0F172A)

    /** Card / surface fill. */
    val Surface = Color(0xFF1B2336)

    /** Raised / variant surface (chips, inputs, grouped rows). */
    val SurfaceVariant = Color(0xFF272F42)

    /** Brand accent — signal teal. */
    val Primary = Color(0xFF2DD4BF)
    val OnPrimary = Color(0xFF03211D)

    /** RUNNING / VERIFIED only — never decorative. */
    val Success = Color(0xFF22C55E)

    /** Warnings, STARTING / PENDING states. */
    val Warning = Color(0xFFF59E0B)

    /** Errors and destructive actions. */
    val Error = Color(0xFFEF4444)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextMuted = Color(0xFF94A3B8)

    /** 1dp card / divider border. */
    val Border = Color(0xFF2B3852)
}
