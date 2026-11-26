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

object AstralGlassTokens {
    val BlurRadius = 16.dp
    const val HazeInputScaleFactor = 0.5f

    // Single-pass backdrop tint for API 31+ hardware blur and solid frosted fallback for API 26-30 / low-RAM.
    val DockBackdropTint = Color(0xDC111319)
    val DockFallbackTint = Color(0xEB101218)
    val SheetBackdropTint = Color(0xE8101218)
    val PanelSurface = Color(0xD9151720)
    val PanelElevated = Color(0xDE1B1E28)
    val CapsuleTint = Color(0xCC181B24)

    // Multi-stop specular rim highlights matching Obsidian edge hierarchy.
    val SpecularTop = Color(0x30FFFFFF)
    val SpecularMid = Color(0x12FFFFFF)
    val SpecularBottom = Color(0x08FFFFFF)

    // Inner glass catchlight wash limited to top slice of surfaces.
    val TopSheenStart = Color(0x16FFFFFF)
    val TopSheenMid = Color(0x05FFFFFF)

    val DockCorner = 24.dp
    val CapsuleCorner = 16.dp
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
    val SectionTop = 32.dp
    val SectionContentGap = 20.dp
    val ListItemGap = 8.dp
}

object AstralShapeTokens {
    val BadgeCorner = 6.dp
    val ArtworkCorner = 12.dp
    val ButtonCorner = 12.dp
    val SurfaceCorner = 12.dp
    val PrimaryControlCorner = 18.dp
    val SheetCorner = 20.dp
    val ChipPillCorner = 20.dp
    val HairlineStroke = 1.dp
}
