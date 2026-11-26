package com.fahriadison.astral.core.designsystem

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

private object ArtworkMeshCache {
    private val cache = LruCache<String, ImageBitmap>(24)

    fun get(uri: String): ImageBitmap? = cache.get(uri)

    fun put(uri: String, bitmap: ImageBitmap) {
        cache.put(uri, bitmap)
    }
}

/**
 * Renders a precomputed 32x32 soft-sampled artwork color mesh underneath a dark obsidian scrim.
 * Keeps GPU fill rate flat (zero runtime RenderEffect shaders) for 4 GB RAM devices.
 */
@Composable
fun ArtworkMeshBackdrop(
    artworkUri: String?,
    canvasColor: Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val meshBitmap by produceState<Pair<String?, ImageBitmap?>>(
        initialValue = artworkUri to artworkUri?.let { ArtworkMeshCache.get(it) },
        key1 = artworkUri,
    ) {
        if (artworkUri.isNullOrBlank()) {
            value = null to null
            return@produceState
        }
        ArtworkMeshCache.get(artworkUri)?.let { cached ->
            value = artworkUri to cached
            return@produceState
        }
        val built = withContext(Dispatchers.Default) {
            buildDarkObsidianMeshBitmap(context.applicationContext, artworkUri)
        }
        if (built != null) {
            ArtworkMeshCache.put(artworkUri, built)
        }
        value = artworkUri to built
    }

    Crossfade(
        targetState = meshBitmap.second,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "artwork_mesh_crossfade",
        modifier = modifier,
    ) { bmp ->
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (bmp != null) {
                drawImage(
                    image = bmp,
                    dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
                    alpha = 0.55f,
                    filterQuality = FilterQuality.Low,
                )
            }
            drawRect(
                brush = Brush.verticalGradient(
                    0.0f to canvasColor.copy(alpha = 0.52f),
                    0.45f to canvasColor.copy(alpha = 0.72f),
                    0.82f to canvasColor.copy(alpha = 0.94f),
                    1.0f to canvasColor,
                ),
            )
        }
    }
}

private fun buildDarkObsidianMeshBitmap(context: Context, artworkUri: String): ImageBitmap? {
    val uri = runCatching { Uri.parse(artworkUri) }.getOrNull() ?: return null
    val source = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        var sampleSize = 1
        while ((bounds.outWidth / sampleSize) > 96 && (bounds.outHeight / sampleSize) > 96) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        }
    }.getOrNull() ?: return null

    return try {
        val w = source.width
        val h = source.height
        val srcPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)

        val grid = 6
        val gridR = FloatArray(grid * grid)
        val gridG = FloatArray(grid * grid)
        val gridB = FloatArray(grid * grid)
        val hsl = FloatArray(3)

        for (gy in 0 until grid) {
            val yStart = (gy * h) / grid
            val yEnd = (((gy + 1) * h) / grid).coerceAtLeast(yStart + 1)
            for (gx in 0 until grid) {
                val xStart = (gx * w) / grid
                val xEnd = (((gx + 1) * w) / grid).coerceAtLeast(xStart + 1)
                var sumR = 0L
                var sumG = 0L
                var sumB = 0L
                var count = 0
                for (y in yStart until yEnd) {
                    val rowOffset = y * w
                    for (x in xStart until xEnd) {
                        val px = srcPixels[rowOffset + x]
                        sumR += (px shr 16) and 0xFF
                        sumG += (px shr 8) and 0xFF
                        sumB += px and 0xFF
                        count++
                    }
                }
                val safeCount = count.coerceAtLeast(1)
                val avgRgb = ((sumR / safeCount).toInt() shl 16) or
                    ((sumG / safeCount).toInt() shl 8) or
                    (sumB / safeCount).toInt() or
                    (0xFF shl 24)
                rgbToHsl(avgRgb, hsl)
                hsl[1] = (hsl[1] * 1.15f).coerceIn(0f, 0.72f)
                hsl[2] = hsl[2].coerceIn(0.06f, 0.24f)
                val clamped = hslToRgb(hsl)
                val idx = gy * grid + gx
                gridR[idx] = ((clamped shr 16) and 0xFF).toFloat()
                gridG[idx] = ((clamped shr 8) and 0xFF).toFloat()
                gridB[idx] = (clamped and 0xFF).toFloat()
            }
        }

        val meshSize = 32
        val outPixels = IntArray(meshSize * meshSize)
        val maxGrid = (grid - 1).toFloat()
        for (y in 0 until meshSize) {
            val fy = (y.toFloat() / (meshSize - 1)) * maxGrid
            val y0 = fy.toInt().coerceIn(0, grid - 1)
            val y1 = (y0 + 1).coerceAtMost(grid - 1)
            val wy = smoothstep(fy - y0)
            for (x in 0 until meshSize) {
                val fx = (x.toFloat() / (meshSize - 1)) * maxGrid
                val x0 = fx.toInt().coerceIn(0, grid - 1)
                val x1 = (x0 + 1).coerceAtMost(grid - 1)
                val wx = smoothstep(fx - x0)

                val r = bilerp(gridR, grid, x0, x1, y0, y1, wx, wy).roundToInt().coerceIn(0, 255)
                val g = bilerp(gridG, grid, x0, x1, y0, y1, wx, wy).roundToInt().coerceIn(0, 255)
                val b = bilerp(gridB, grid, x0, x1, y0, y1, wx, wy).roundToInt().coerceIn(0, 255)
                outPixels[y * meshSize + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val meshBmp = Bitmap.createBitmap(outPixels, meshSize, meshSize, Bitmap.Config.ARGB_8888)
        meshBmp.asImageBitmap()
    } catch (_: Exception) {
        null
    } finally {
        if (!source.isRecycled) {
            source.recycle()
        }
    }
}

private fun smoothstep(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

private fun bilerp(
    grid: FloatArray,
    stride: Int,
    x0: Int,
    x1: Int,
    y0: Int,
    y1: Int,
    wx: Float,
    wy: Float,
): Float {
    val top = grid[y0 * stride + x0] * (1f - wx) + grid[y0 * stride + x1] * wx
    val bottom = grid[y1 * stride + x0] * (1f - wx) + grid[y1 * stride + x1] * wx
    return top * (1f - wy) + bottom * wy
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
