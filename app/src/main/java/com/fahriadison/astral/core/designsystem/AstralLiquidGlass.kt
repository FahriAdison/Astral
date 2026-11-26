package com.fahriadison.astral.core.designsystem

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fahriadison.astral.core.model.AstralVisualStyle
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

val LocalAstralVisualStyle = staticCompositionLocalOf { AstralVisualStyle.LIQUID_GLASS }
val LocalAstralBottomBarPadding = staticCompositionLocalOf { 0.dp }
val LocalAstralHazeState = staticCompositionLocalOf<HazeState?> { null }

@Immutable
data class AstralLiquidGlassCapabilities(
    val blurSupported: Boolean,
)

enum class AstralGlassTier {
    DockBar,
    SheetHeader,
    ElevatedSurface,
}

@Composable
fun rememberLiquidGlassCapabilities(): AstralLiquidGlassCapabilities {
    val context = LocalContext.current
    return remember(context) {
        val apiSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = activityManager?.isLowRamDevice == true
        AstralLiquidGlassCapabilities(blurSupported = apiSupported && !isLowRam)
    }
}

fun astralSpecularRimBrush(emphasized: Boolean = false): Brush = Brush.verticalGradient(
    colors = if (emphasized) {
        listOf(
            Color(0x42FFFFFF),
            Color(0x18FFFFFF),
            AstralGlassTokens.SpecularBottom,
        )
    } else {
        listOf(
            AstralGlassTokens.SpecularTop,
            AstralGlassTokens.SpecularMid,
            AstralGlassTokens.SpecularBottom,
        )
    },
)

fun astralTopSheenBrush(): Brush = Brush.verticalGradient(
    colors = listOf(
        AstralGlassTokens.TopSheenStart,
        AstralGlassTokens.TopSheenMid,
        Color.Transparent,
    ),
)

/**
 * Lightweight Liquid Glass container tuned for 4 GB RAM devices: hardware backdrop blur runs only
 * when a single shared [hazeState] is supplied on API 31+ non-low-RAM hardware, and degrades
 * cleanly to a translucent specular surface everywhere else.
 */
@OptIn(ExperimentalHazeApi::class)
@Composable
fun AstralGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(AstralShapeTokens.SurfaceCorner),
    tier: AstralGlassTier = AstralGlassTier.ElevatedSurface,
    hazeState: HazeState? = null,
    solidColor: Color = AstralColors.Surface1,
    solidBorderColor: Color = AstralColors.BorderSubtle,
    borderWidth: Dp = 1.dp,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val visualStyle = LocalAstralVisualStyle.current
    val capabilities = rememberLiquidGlassCapabilities()
    val isLiquid = visualStyle == AstralVisualStyle.LIQUID_GLASS

    val translucentFill = when (tier) {
        AstralGlassTier.DockBar -> AstralGlassTokens.DockFallbackTint
        AstralGlassTier.SheetHeader -> AstralGlassTokens.CapsuleTint
        AstralGlassTier.ElevatedSurface -> AstralGlassTokens.PanelSurface
    }

    val surfaceModifier = Modifier
        .clip(shape)
        .let { base ->
            when {
                isLiquid && hazeState != null -> {
                    val liveTint = HazeTint(
                        color = AstralGlassTokens.DockBackdropTint,
                        blendMode = BlendMode.SrcOver,
                    )
                    val fallbackGlassTint = HazeTint(
                        color = AstralGlassTokens.DockFallbackTint,
                        blendMode = BlendMode.SrcOver,
                    )
                    base.hazeEffect(state = hazeState) {
                        blurEnabled = capabilities.blurSupported
                        blurRadius = AstralGlassTokens.BlurRadius
                        inputScale = HazeInputScale.Fixed(AstralGlassTokens.HazeInputScaleFactor)
                        noiseFactor = 0f
                        backgroundColor = AstralColors.Void
                        tints = listOf(liveTint)
                        fallbackTint = fallbackGlassTint
                    }
                }
                isLiquid -> base.background(color = translucentFill)
                else -> base.background(color = solidColor)
            }
        }
        .let { base ->
            if (isLiquid) {
                base
                    .background(brush = astralTopSheenBrush())
                    .border(
                        width = borderWidth,
                        brush = astralSpecularRimBrush(),
                        shape = shape,
                    )
            } else {
                base.border(
                    width = AstralShapeTokens.HairlineStroke,
                    color = solidBorderColor,
                    shape = shape,
                )
            }
        }

    Box(
        modifier = modifier
            .then(surfaceModifier)
            .padding(contentPadding),
    ) {
        CompositionLocalProvider(LocalContentColor provides AstralColors.TextPrimary) {
            content()
        }
    }
}
