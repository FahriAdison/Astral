package com.fahriadison.astral.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Obsidian Studio color, spacing, and shape tokens (PRD Section 4.2).
 * OLED-first high-contrast surfaces using hairline strokes instead of shadows.
 */
object AstralColors {
    val Void = Color(0xFF070709)
    val PureBlack = Color(0xFF000000)
    val Surface1 = Color(0xFF111216)
    val Surface2 = Color(0xFF191B22)
    val BorderSubtle = Color(0x14FFFFFF)
    val TextPrimary = Color(0xFFF2F4F8)
    val TextSecondary = Color(0xFF9499A6)
    val AccentDefault = Color(0xFFE2E8F0)
    val ScrubberInactive = Color(0xFF2A2D35)
    val Error = Color(0xFFF87171)
}

object AstralSpacing {
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 20.dp
    val Xxl = 24.dp
    val Xxxl = 32.dp

    val ScreenHorizontal = 16.dp
    val MinTouchTarget = 48.dp
}

object AstralShapeTokens {
    val BadgeCorner = 6.dp
    val ArtworkCorner = 12.dp
    val ButtonCorner = 12.dp
    val SurfaceCorner = 12.dp
    val PrimaryControlCorner = 18.dp
    val SheetCorner = 20.dp
    val HairlineStroke = 1.dp
}
