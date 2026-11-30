package com.mobilehost.app.ui.theme

import androidx.compose.ui.unit.dp

/**
 * Spacing scale for the whole app: 4 / 8 / 12 / 16 / 20 / 24 / 32.
 * Screens use [ScreenPadding] horizontally, [SectionGap] between
 * sections and [GroupGap] inside a group — nothing else.
 */
object Dimens {
    val Space4 = 4.dp
    val Space8 = 8.dp
    val Space12 = 12.dp
    val Space16 = 16.dp
    val Space20 = 20.dp
    val Space24 = 24.dp
    val Space32 = 32.dp

    /** Horizontal padding on every screen. */
    val ScreenPadding = 16.dp

    /** Vertical gap between sections / cards. */
    val SectionGap = 16.dp

    /** Vertical gap inside a group of rows. */
    val GroupGap = 8.dp

    /** Inner padding of every card. */
    val CardPadding = 16.dp
    val CardRadius = 16.dp
    val ButtonRadius = 12.dp

    /** Minimum height for buttons and any touch target. */
    val MinTouchTarget = 48.dp
}
