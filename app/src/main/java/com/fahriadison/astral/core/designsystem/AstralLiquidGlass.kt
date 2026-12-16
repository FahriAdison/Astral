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
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.lerp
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
val LocalAstralGlassCapabilities = staticCompositionLocalOf<AstralLiquidGlassCapabilities?> { null }

private const val LOW_RAM_TOTAL_BYTES_THRESHOLD = 3L * 1024L * 1024L * 1024L
private const val CONSTRAINED_RAM_TOTAL_BYTES_THRESHOLD = 4_500_000_000L
private const val LOW_RAM_MEMORY_CLASS_MB = 128

internal fun shouldUseLowRamProfile(
    isLowRamDeviceFlag: Boolean,
    memoryClassMb: Int,
    totalMemBytes: Long,
): Boolean {
    if (isLowRamDeviceFlag) return true
    if (memoryClassMb in 1..LOW_RAM_MEMORY_CLASS_MB) return true
    if (totalMemBytes in 1L..LOW_RAM_TOTAL_BYTES_THRESHOLD) return true
    return false
}

internal fun shouldUseCompactMediaDecode(
    isLowRam: Boolean,
    totalMemBytes: Long,
): Boolean {
    if (isLowRam) return true
    return totalMemBytes in 1L..CONSTRAINED_RAM_TOTAL_BYTES_THRESHOLD
}

@Immutable
data class AstralLiquidGlassCapabilities(
    val blurSupported: Boolean,
    val isLowRam: Boolean = false,
    val compactMediaDecode: Boolean = isLowRam,
    val enableSpecularRim: Boolean = !isLowRam,
    val animationDurationScale: Float = if (isLowRam) 0.35f else 1.0f,
) {
    fun scaleDurationMs(normalMs: Int, minMs: Int = 0): Int =
        if (!isLowRam) normalMs else (normalMs * animationDurationScale).toInt().coerceAtLeast(minMs)
}

object AstralDeviceCapabilities {
    @Volatile
    private var cachedLowRam: Boolean? = null

    @Volatile
    private var cachedCompactMediaDecode: Boolean? = null

    fun isLowRamDevice(context: Context): Boolean {
        cachedLowRam?.let { return it }
        val resolved = runCatching {
            val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am == null) {
                false
            } else {
                val memInfo = ActivityManager.MemoryInfo()
                am.getMemoryInfo(memInfo)
                shouldUseLowRamProfile(
                    isLowRamDeviceFlag = am.isLowRamDevice,
                    memoryClassMb = am.memoryClass,
                    totalMemBytes = memInfo.totalMem,
                )
            }
        }.getOrDefault(false)
        cachedLowRam = resolved
        return resolved
    }

    fun isCompactMediaDecodeDevice(context: Context): Boolean {
        cachedCompactMediaDecode?.let { return it }
        val lowRam = isLowRamDevice(context)
        val resolved = if (lowRam) {
            true
        } else {
            runCatching {
                val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                if (am == null) {
                    false
                } else {
                    val memInfo = ActivityManager.MemoryInfo()
                    am.getMemoryInfo(memInfo)
                    shouldUseCompactMediaDecode(
                        isLowRam = false,
                        totalMemBytes = memInfo.totalMem,
                    )
                }
            }.getOrDefault(false)
        }
        cachedCompactMediaDecode = resolved
        return resolved
    }

    fun capabilities(context: Context): AstralLiquidGlassCapabilities {
        val lowRam = isLowRamDevice(context)
        val compactDecode = isCompactMediaDecodeDevice(context)
        val apiSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        return AstralLiquidGlassCapabilities(
            blurSupported = apiSupported && !lowRam,
            isLowRam = lowRam,
            compactMediaDecode = compactDecode,
            enableSpecularRim = !lowRam,
            animationDurationScale = if (lowRam) 0.35f else 1.0f,
        )
    }
}

enum class AstralGlassTier {
    DockBar,
    SheetHeader,
    ElevatedSurface,
    TranslucentFrost,
}

@Composable
fun rememberLiquidGlassCapabilities(): AstralLiquidGlassCapabilities {
    LocalAstralGlassCapabilities.current?.let { return it }
    val context = LocalContext.current
    return remember(context) { AstralDeviceCapabilities.capabilities(context) }
}

fun astralSpecularRimBrush(
    emphasized: Boolean = false,
    accentTint: Color = Color.Transparent,
): Brush {
    val hasAccent = accentTint != Color.Transparent && accentTint != Color.Unspecified
    val topBase = if (emphasized) Color(0x66FFFFFF) else AstralGlassTokens.SpecularTop
    val bottomBase = if (emphasized) Color(0x2EFFFFFF) else AstralGlassTokens.SpecularBottom
    val edgeHighlight = if (hasAccent) {
        lerp(topBase, accentTint, if (emphasized) 0.32f else 0.20f)
    } else {
        topBase
    }
    val bottomBounce = if (hasAccent) {
        lerp(bottomBase, accentTint, if (emphasized) 0.24f else 0.14f)
    } else {
        bottomBase
    }
    return Brush.linearGradient(
        colors = listOf(
            edgeHighlight,
            AstralGlassTokens.SpecularMid,
            bottomBounce,
        ),
    )
}

fun astralTopSheenBrush(accentTint: Color = Color.Transparent): Brush {
    val hasAccent = accentTint != Color.Transparent && accentTint != Color.Unspecified
    val start = if (hasAccent) {
        lerp(AstralGlassTokens.TopSheenStart, accentTint, 0.18f)
    } else {
        AstralGlassTokens.TopSheenStart
    }
    return Brush.verticalGradient(
        0.0f to start,
        0.28f to AstralGlassTokens.TopSheenMid,
        0.65f to Color.Transparent,
    )
}

fun astralFrostedJellyBrush(
    tier: AstralGlassTier,
    accentTint: Color = Color.Transparent,
): Brush {
    val hasAccent = accentTint != Color.Transparent && accentTint != Color.Unspecified
    fun tint(base: Color, ratio: Float): Color = if (hasAccent) lerp(base, accentTint, ratio) else base
    return when (tier) {
        AstralGlassTier.DockBar -> Brush.verticalGradient(
            0.0f to tint(AstralGlassTokens.DockJellyTop, 0.11f),
            0.42f to tint(AstralGlassTokens.DockJellyMid, 0.08f),
            1.0f to tint(AstralGlassTokens.DockJellyBottom, 0.05f),
        )
        AstralGlassTier.SheetHeader -> Brush.verticalGradient(
            0.0f to tint(AstralGlassTokens.CapsuleTint, 0.12f),
            0.55f to tint(AstralGlassTokens.PanelSurface, 0.08f),
            1.0f to tint(AstralGlassTokens.DockFallbackTint, 0.06f),
        )
        AstralGlassTier.ElevatedSurface -> Brush.verticalGradient(
            0.0f to tint(AstralGlassTokens.PanelElevated, 0.10f),
            0.50f to tint(AstralGlassTokens.PanelSurface, 0.07f),
            1.0f to tint(AstralGlassTokens.DockFallbackTint, 0.05f),
        )
        AstralGlassTier.TranslucentFrost -> Brush.verticalGradient(
            0.0f to tint(AstralGlassTokens.FrostFallbackTop, 0.09f),
            0.55f to tint(AstralGlassTokens.FrostLiveTint, 0.07f),
            1.0f to tint(AstralGlassTokens.FrostFallbackBottom, 0.06f),
        )
    }
}

/**
 * Lightweight Liquid Glass container tuned for 4 GB RAM devices: hardware backdrop blur runs only
 * when a single shared [hazeState] is supplied on API 31+ non-low-RAM hardware, and degrades
 * cleanly to a multi-stop frosted jelly scrim gradient below API 31 or on nested surfaces.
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
    val accentTint = MaterialTheme.colorScheme.primary

    val surfaceModifier = Modifier
        .clip(shape)
        .let { base ->
            when {
                isLiquid && hazeState != null && capabilities.blurSupported -> {
                    val isLightFrost = tier == AstralGlassTier.TranslucentFrost
                    val chromaWash = HazeTint(
                        color = accentTint.copy(alpha = if (isLightFrost) 0.06f else 0.09f),
                        blendMode = BlendMode.SrcOver,
                    )
                    val baseLive = if (isLightFrost) AstralGlassTokens.FrostLiveTint else AstralGlassTokens.DockBackdropTint
                    val baseFallback = if (isLightFrost) AstralGlassTokens.FrostFallbackBottom else AstralGlassTokens.DockFallbackTint
                    val liveTint = HazeTint(
                        color = lerp(baseLive, accentTint, 0.07f),
                        blendMode = BlendMode.SrcOver,
                    )
                    val fallbackGlassTint = HazeTint(
                        color = lerp(baseFallback, accentTint, 0.08f),
                        blendMode = BlendMode.SrcOver,
                    )
                    base.hazeEffect(state = hazeState) {
                        blurEnabled = true
                        blurRadius = AstralGlassTokens.BlurRadius
                        inputScale = HazeInputScale.Fixed(AstralGlassTokens.HazeInputScaleFactor)
                        noiseFactor = 0f
                        backgroundColor = if (isLightFrost) Color.Transparent else AstralColors.Void
                        tints = listOf(chromaWash, liveTint)
                        fallbackTint = fallbackGlassTint
                    }
                }
                isLiquid && capabilities.isLowRam -> {
                    val staticFrost = when (tier) {
                        AstralGlassTier.DockBar -> AstralGlassTokens.DockFallbackTint
                        AstralGlassTier.TranslucentFrost -> AstralGlassTokens.FrostFallbackBottom
                        AstralGlassTier.SheetHeader, AstralGlassTier.ElevatedSurface -> AstralGlassTokens.PanelSurface
                    }
                    base.background(color = staticFrost)
                }
                isLiquid -> base.background(brush = astralFrostedJellyBrush(tier = tier, accentTint = accentTint))
                else -> base.background(color = solidColor)
            }
        }
        .let { base ->
            if (isLiquid && capabilities.enableSpecularRim) {
                base
                    .background(brush = astralTopSheenBrush(accentTint))
                    .border(
                        width = borderWidth,
                        brush = astralSpecularRimBrush(
                            emphasized = tier != AstralGlassTier.ElevatedSurface,
                            accentTint = accentTint,
                        ),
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
