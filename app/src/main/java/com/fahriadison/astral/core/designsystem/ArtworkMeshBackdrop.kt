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

private object ArtworkBackdropCache {
    private val cache = LruCache<String, ImageBitmap>(16)

    fun get(uri: String): ImageBitmap? = cache.get(uri)

    fun put(uri: String, bitmap: ImageBitmap) {
        cache.put(uri, bitmap)
    }
}

/**
 * Full-bleed blurred & lifted artwork backdrop with a WCAG AA vertical scrim.
 * Pre-blurs a 144px off-thread bitmap via a 3-pass separable box blur so zero GPU
 * RenderEffect layers nest behind Haze glass sheets on 4 GB RAM devices.
 */
@Composable
fun ArtworkMeshBackdrop(
    artworkUri: String?,
    canvasColor: Color,
    modifier: Modifier = Modifier,
    fullScreenArtworkBackdrop: Boolean = true,
    strongScrim: Boolean = false,
) {
    val context = LocalContext.current
    val activeUri = if (fullScreenArtworkBackdrop) artworkUri else null
    val backdropState by produceState<Pair<String?, ImageBitmap?>>(
        initialValue = activeUri to activeUri?.let { ArtworkBackdropCache.get(it) },
        key1 = activeUri,
    ) {
        if (activeUri.isNullOrBlank()) {
            value = null to null
            return@produceState
        }
        ArtworkBackdropCache.get(activeUri)?.let { cached ->
            value = activeUri to cached
            return@produceState
        }
        val built = withContext(Dispatchers.IO) {
            buildFullBleedBackdropBitmap(context.applicationContext, activeUri)
        }
        if (built != null) {
            ArtworkBackdropCache.put(activeUri, built)
        }
        value = activeUri to built
    }

    Crossfade(
        targetState = backdropState.second,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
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
                drawImage(
                    image = bmp,
                    srcOffset = srcOffset,
                    srcSize = srcSize,
                    dstSize = IntSize(canvasW, canvasH),
                    alpha = if (strongScrim) 0.36f else 0.78f,
                    filterQuality = FilterQuality.Medium,
                )
            }
            val scrim = if (strongScrim) {
                Brush.verticalGradient(
                    0.0f to canvasColor.copy(alpha = 0.84f),
                    0.50f to canvasColor.copy(alpha = 0.88f),
                    1.0f to canvasColor.copy(alpha = 0.96f),
                )
            } else {
                Brush.verticalGradient(
                    0.0f to canvasColor.copy(alpha = 0.68f),
                    0.18f to canvasColor.copy(alpha = 0.42f),
                    0.48f to canvasColor.copy(alpha = 0.56f),
                    0.72f to canvasColor.copy(alpha = 0.84f),
                    0.90f to canvasColor.copy(alpha = 0.95f),
                    1.0f to canvasColor,
                )
            }
            drawRect(brush = scrim)
        }
    }
}

private fun buildFullBleedBackdropBitmap(context: Context, artworkUri: String): ImageBitmap? {
    val decoded = AstralRemoteArtFetcher.decodeSampledBitmap(
        context = context,
        artworkUri = artworkUri,
        targetPx = 192,
        maxRemoteBytes = 2 * 1024 * 1024,
    ) ?: return null

    var scaled: Bitmap? = null
    return try {
        val maxSide = 144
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
            hsl[1] = (hsl[1] * 1.24f).coerceIn(0f, 0.85f)
            hsl[2] = (hsl[2] * 1.12f).coerceIn(0.08f, 0.42f)
            pixels[i] = hslToRgb(hsl)
        }

        // Three separable box-blur passes approximate a Gaussian backdrop blur in O(w * h).
        repeat(3) {
            boxBlurHorizontal(pixels, scratch, w, h, radius = 12)
            boxBlurVertical(scratch, pixels, w, h, radius = 12)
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
