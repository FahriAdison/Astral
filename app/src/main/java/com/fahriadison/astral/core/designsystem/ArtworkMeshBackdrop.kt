package com.fahriadison.astral.core.designsystem

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.fahriadison.astral.core.audio.AstralRemoteArtFetcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

enum class BackdropScrimProfile {
    PLAYER,
    APP_WALLPAPER,
}

private object ArtworkBackdropCache {
    private val cache = LruCache<String, ImageBitmap>(18)

    fun get(key: String): ImageBitmap? = cache.get(key)

    fun put(key: String, bitmap: ImageBitmap) {
        cache.put(key, bitmap)
    }
}

/**
 * Full-bleed blurred artwork or user wallpaper backdrop with a WCAG AA vertical scrim.
 * Pre-blurs an off-thread bitmap via a 3-pass separable box blur so zero GPU
 * RenderEffect layers nest behind Haze glass sheets.
 */
@Composable
fun ArtworkMeshBackdrop(
    artworkUri: String?,
    canvasColor: Color,
    modifier: Modifier = Modifier,
    fallbackMediaUri: String? = null,
    fullScreenArtworkBackdrop: Boolean = true,
    strongScrim: Boolean = false,
    scrimProfile: BackdropScrimProfile = BackdropScrimProfile.PLAYER,
) {
    val context = LocalContext.current
    val capabilities = rememberLiquidGlassCapabilities()
    val isLowRam = capabilities.isLowRam
    val compactMediaDecode = capabilities.compactMediaDecode
    val activePrimary = if (fullScreenArtworkBackdrop) artworkUri?.takeIf { it.isNotBlank() } else null
    val activeFallback = if (fullScreenArtworkBackdrop) fallbackMediaUri?.takeIf { it.isNotBlank() } else null
    val cacheKey = if (activePrimary != null || activeFallback != null) {
        val tier = when {
            isLowRam -> "LR"
            compactMediaDecode -> "CR"
            else -> "HQ"
        }
        "$tier|${scrimProfile.name}|${activePrimary.orEmpty()}|${activeFallback.orEmpty()}"
    } else {
        null
    }

    val backdropState by produceState<Pair<String?, ImageBitmap?>>(
        initialValue = cacheKey to cacheKey?.let { ArtworkBackdropCache.get(it) },
        key1 = cacheKey,
        key2 = compactMediaDecode,
    ) {
        if (cacheKey == null) {
            value = null to null
            return@produceState
        }
        ArtworkBackdropCache.get(cacheKey)?.let { cached ->
            value = cacheKey to cached
            return@produceState
        }
        val built = withContext(Dispatchers.IO) {
            buildFullBleedBackdropBitmap(
                context = context.applicationContext,
                primaryUri = activePrimary,
                fallbackMediaUri = activeFallback,
                scrimProfile = scrimProfile,
                isLowRam = isLowRam,
                compactMediaDecode = compactMediaDecode,
            )
        }
        if (built != null) {
            ArtworkBackdropCache.put(cacheKey, built)
        }
        value = cacheKey to built
    }

    val scrim = remember(canvasColor, scrimProfile, strongScrim) {
        when {
            scrimProfile == BackdropScrimProfile.APP_WALLPAPER -> Brush.verticalGradient(
                0.0f to canvasColor.copy(alpha = 0.36f),
                0.40f to canvasColor.copy(alpha = 0.52f),
                1.0f to canvasColor.copy(alpha = 0.76f),
            )
            strongScrim -> Brush.verticalGradient(
                0.00f to canvasColor.copy(alpha = 0.42f),
                0.22f to canvasColor.copy(alpha = 0.28f),
                0.48f to canvasColor.copy(alpha = 0.36f),
                0.70f to canvasColor.copy(alpha = 0.58f),
                0.88f to canvasColor.copy(alpha = 0.82f),
                1.00f to canvasColor.copy(alpha = 0.96f),
            )
            else -> Brush.verticalGradient(
                0.00f to canvasColor.copy(alpha = 0.34f),
                0.12f to canvasColor.copy(alpha = 0.08f),
                0.28f to canvasColor.copy(alpha = 0.04f),
                0.44f to canvasColor.copy(alpha = 0.12f),
                0.58f to canvasColor.copy(alpha = 0.30f),
                0.72f to canvasColor.copy(alpha = 0.56f),
                0.85f to canvasColor.copy(alpha = 0.80f),
                0.94f to canvasColor.copy(alpha = 0.94f),
                1.00f to canvasColor.copy(alpha = 1.00f),
            )
        }
    }

    val fadeDurationMs = capabilities.scaleDurationMs(480, minMs = 120)
    Crossfade(
        targetState = backdropState.second,
        animationSpec = tween(durationMillis = fadeDurationMs, easing = FastOutSlowInEasing),
        label = "artwork_backdrop_crossfade",
        modifier = modifier,
    ) { bmp ->
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(color = canvasColor)
            val canvasW = size.width.roundToInt().coerceAtLeast(1)
            val canvasH = size.height.roundToInt().coerceAtLeast(1)
            if (bmp != null && bmp.width > 0 && bmp.height > 0) {
                val bw = bmp.width
                val bh = bmp.height
                val canvasAspect = canvasW.toFloat() / canvasH.toFloat()
                val bmpAspect = bw.toFloat() / bh.toFloat()
                val srcOffset: IntOffset
                val srcSize: IntSize
                if (bmpAspect > canvasAspect) {
                    val cropW = (bh * canvasAspect).roundToInt().coerceIn(1, bw)
                    srcOffset = IntOffset(((bw - cropW) / 2).coerceAtLeast(0), 0)
                    srcSize = IntSize(cropW, bh)
                } else {
                    val cropH = (bw / canvasAspect).roundToInt().coerceIn(1, bh)
                    srcOffset = IntOffset(0, ((bh - cropH) / 2).coerceAtLeast(0))
                    srcSize = IntSize(bw, cropH)
                }
                val imageAlpha = when {
                    scrimProfile == BackdropScrimProfile.APP_WALLPAPER -> 0.94f
                    strongScrim -> 0.80f
                    else -> 0.98f
                }
                drawImage(
                    image = bmp,
                    srcOffset = srcOffset,
                    srcSize = srcSize,
                    dstSize = IntSize(canvasW, canvasH),
                    alpha = imageAlpha,
                    filterQuality = if (compactMediaDecode) FilterQuality.Low else FilterQuality.Medium,
                )
            }
            drawRect(brush = scrim)
        }
    }
}

private fun buildFullBleedBackdropBitmap(
    context: Context,
    primaryUri: String?,
    fallbackMediaUri: String?,
    scrimProfile: BackdropScrimProfile,
    isLowRam: Boolean,
    compactMediaDecode: Boolean,
): ImageBitmap? {
    val decodeTargetPx = when {
        isLowRam -> 96
        compactMediaDecode -> 180
        else -> 360
    }
    val maxRemoteBytes = if (compactMediaDecode) 1024 * 1024 else 4 * 1024 * 1024
    val decoded = AstralRemoteArtFetcher.decodeSampledBitmap(
        context = context,
        artworkUri = primaryUri,
        targetPx = decodeTargetPx,
        maxRemoteBytes = maxRemoteBytes,
        fallbackMediaUri = fallbackMediaUri,
    ) ?: return null

    var scaled: Bitmap? = null
    return try {
        val maxSide = when {
            isLowRam -> 48
            compactMediaDecode -> 112
            else -> 220
        }
        val longest = maxOf(decoded.width, decoded.height).coerceAtLeast(1)
        val targetW = ((decoded.width.toFloat() / longest) * maxSide).roundToInt().coerceIn(16, maxSide)
        val targetH = ((decoded.height.toFloat() / longest) * maxSide).roundToInt().coerceIn(16, maxSide)
        scaled = if (decoded.width == targetW && decoded.height == targetH) {
            decoded
        } else {
            Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
        }

        val w = scaled.width
        val h = scaled.height
        val count = w * h
        val pixels = IntArray(count)
        val scratch = IntArray(count)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)

        val hsl = FloatArray(3)
        for (i in 0 until count) {
            rgbToHsl(pixels[i], hsl)
            if (scrimProfile == BackdropScrimProfile.APP_WALLPAPER) {
                hsl[1] = (hsl[1] * 1.05f).coerceIn(0f, 0.85f)
                hsl[2] = (hsl[2] * 0.58f + 0.12f).coerceIn(0.18f, 0.52f)
            } else {
                hsl[1] = (hsl[1] * 1.18f).coerceIn(0f, 0.92f)
                hsl[2] = (hsl[2] * 0.78f + 0.08f).coerceIn(0.18f, 0.72f)
            }
            pixels[i] = hslToRgb(hsl)
        }

        val (passes, blurRadius) = when {
            isLowRam -> 1 to 3
            compactMediaDecode -> 2 to 6
            scrimProfile == BackdropScrimProfile.APP_WALLPAPER -> 2 to 6
            else -> 3 to 11
        }
        repeat(passes) {
            boxBlurHorizontal(pixels, scratch, w, h, radius = blurRadius)
            boxBlurVertical(scratch, pixels, w, h, radius = blurRadius)
        }

        Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
    } catch (_: Exception) {
        null
    } finally {
        if (scaled != null && scaled !== decoded && !scaled.isRecycled) {
            scaled.recycle()
        }
        if (!decoded.isRecycled) {
            decoded.recycle()
        }
    }
}

private fun boxBlurHorizontal(
    src: IntArray,
    dst: IntArray,
    width: Int,
    height: Int,
    radius: Int,
) {
    val window = radius * 2 + 1
    for (y in 0 until height) {
        val rowOffset = y * width
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (i in -radius..radius) {
            val px = src[rowOffset + i.coerceIn(0, width - 1)]
            rSum += (px shr 16) and 0xFF
            gSum += (px shr 8) and 0xFF
            bSum += px and 0xFF
        }
        for (x in 0 until width) {
            dst[rowOffset + x] = (0xFF shl 24) or
                ((rSum / window) shl 16) or
                ((gSum / window) shl 8) or
                (bSum / window)
            val addPx = src[rowOffset + (x + radius + 1).coerceIn(0, width - 1)]
            val subPx = src[rowOffset + (x - radius).coerceIn(0, width - 1)]
            rSum += ((addPx shr 16) and 0xFF) - ((subPx shr 16) and 0xFF)
            gSum += ((addPx shr 8) and 0xFF) - ((subPx shr 8) and 0xFF)
            bSum += (addPx and 0xFF) - (subPx and 0xFF)
        }
    }
}

private fun boxBlurVertical(
    src: IntArray,
    dst: IntArray,
    width: Int,
    height: Int,
    radius: Int,
) {
    val window = radius * 2 + 1
    for (x in 0 until width) {
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (i in -radius..radius) {
            val px = src[i.coerceIn(0, height - 1) * width + x]
            rSum += (px shr 16) and 0xFF
            gSum += (px shr 8) and 0xFF
            bSum += px and 0xFF
        }
        for (y in 0 until height) {
            dst[y * width + x] = (0xFF shl 24) or
                ((rSum / window) shl 16) or
                ((gSum / window) shl 8) or
                (bSum / window)
            val addPx = src[(y + radius + 1).coerceIn(0, height - 1) * width + x]
            val subPx = src[(y - radius).coerceIn(0, height - 1) * width + x]
            rSum += ((addPx shr 16) and 0xFF) - ((subPx shr 16) and 0xFF)
            gSum += ((addPx shr 8) and 0xFF) - ((subPx shr 8) and 0xFF)
            bSum += (addPx and 0xFF) - (subPx and 0xFF)
        }
    }
}

private fun rgbToHsl(rgb: Int, out: FloatArray) {
    val r = ((rgb shr 16) and 0xFF) / 255f
    val g = ((rgb shr 8) and 0xFF) / 255f
    val b = (rgb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val l = (max + min) / 2f
    if (max == min) {
        out[0] = 0f
        out[1] = 0f
        out[2] = l
        return
    }
    val d = max - min
    val s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
    var h = when (max) {
        r -> (g - b) / d + (if (g < b) 6f else 0f)
        g -> (b - r) / d + 2f
        else -> (r - g) / d + 4f
    }
    h /= 6f
    out[0] = (h * 360f).coerceIn(0f, 360f)
    out[1] = s.coerceIn(0f, 1f)
    out[2] = l.coerceIn(0f, 1f)
}

private fun hslToRgb(hsl: FloatArray): Int {
    val h = (hsl[0] % 360f + 360f) % 360f
    val s = hsl[1].coerceIn(0f, 1f)
    val l = hsl[2].coerceIn(0f, 1f)
    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = l - c / 2f
    val (rf, gf, bf) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val r = ((rf + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((gf + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((bf + m) * 255f).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
