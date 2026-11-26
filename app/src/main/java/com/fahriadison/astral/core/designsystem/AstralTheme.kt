package com.fahriadison.astral.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Typography tokens pairing clean geometric sans with tabular-numeral monospace
 * for technical audio telemetry and playback timestamps (PRD Section 4.2).
 */
object AstralTypography {
    val DisplayTitle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.5).sp,
        color = AstralColors.TextPrimary,
    )

    val TrackTitleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        color = AstralColors.TextPrimary,
    )

    val TrackTitleList = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        color = AstralColors.TextPrimary,
    )

    val SubtitleMeta = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = AstralColors.TextSecondary,
    )

    val TechBadgeMono = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp,
        fontFeatureSettings = "tnum",
        color = AstralColors.TextSecondary,
    )
}

private val MaterialTypography = Typography(
    headlineMedium = AstralTypography.DisplayTitle,
    titleLarge = AstralTypography.TrackTitleLarge,
    titleMedium = AstralTypography.TrackTitleList,
    bodyMedium = AstralTypography.SubtitleMeta,
    labelSmall = AstralTypography.TechBadgeMono,
)

@Composable
fun AstralTheme(
    usePureBlack: Boolean = false,
    accentColor: Color = AstralColors.AccentDefault,
    visualStyle: com.fahriadison.astral.core.model.AstralVisualStyle =
        com.fahriadison.astral.core.model.AstralVisualStyle.LIQUID_GLASS,
    content: @Composable () -> Unit,
) {
    val background = if (usePureBlack) AstralColors.PureBlack else AstralColors.Void
    val colorScheme = darkColorScheme(
        primary = accentColor,
        onPrimary = AstralColors.Void,
        background = background,
        onBackground = AstralColors.TextPrimary,
        surface = AstralColors.Surface1,
        onSurface = AstralColors.TextPrimary,
        surfaceVariant = AstralColors.Surface2,
        onSurfaceVariant = AstralColors.TextSecondary,
        outlineVariant = AstralColors.BorderSubtle,
    )

    androidx.compose.runtime.CompositionLocalProvider(
        LocalAstralVisualStyle provides visualStyle,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MaterialTypography,
            content = content,
        )
    }
}
