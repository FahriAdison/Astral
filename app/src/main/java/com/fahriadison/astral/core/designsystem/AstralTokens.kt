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
    val BlurRadius = 22.dp
    const val HazeInputScaleFactor = 0.5f

    // Single-pass translucent glass tint for API 31+ hardware blur and layered frosted stops for < API 31.
    val DockBackdropTint = Color(0x9E0E1018)
    val DockFallbackTint = Color(0xD4121520)
    val DockJellyTop = Color(0xC2202638)
    val DockJellyMid = Color(0xD9121520)
    val DockJellyBottom = Color(0xEB0A0C12)
    val SheetBackdropTint = Color(0xE010131C)
    val PanelSurface = Color(0xBD161926)
    val PanelElevated = Color(0xCF1F2435)
    val CapsuleTint = Color(0xBD191E2E)
    val FrostLiveTint = Color(0x4A0C101B)
    val FrostFallbackTop = Color(0x5A1A2033)
    val FrostFallbackBottom = Color(0x700B0E18)

    // Multi-stop diagonal specular catchlights matching crystalline edge reflections.
    val SpecularTop = Color(0x52FFFFFF)
    val SpecularMid = Color(0x1CFFFFFF)
    val SpecularBottom = Color(0x26FFFFFF)

    // Inner glass catchlight wash at the top bevel of surfaces.
    val TopSheenStart = Color(0x26FFFFFF)
    val TopSheenMid = Color(0x0AFFFFFF)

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
