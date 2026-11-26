package com.fahriadison.astral.core.audio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Extracts a chroma-clamped accent color from album artwork using AndroidX Palette.
 * Achromatic covers fall back to null so Obsidian Studio keeps Lunar Silver (#E2E8F0).
 */
class ArtworkAccentExtractor(
    private val context: Context,
) {
    private val cache = LruCache<String, Int>(64)

    suspend fun extractAccentArgb(artworkUri: String?): Int? = withContext(Dispatchers.IO) {
        if (artworkUri.isNullOrBlank()) return@withContext null
        val cached = cache.get(artworkUri)
        if (cached != null) {
            return@withContext cached.takeUnless { it == NO_ACCENT_SENTINEL }
        }

        val bitmap = decodeDownsampledBitmap(artworkUri) ?: return@withContext null
        return@withContext try {
            val palette = Palette.from(bitmap).maximumColorCount(16).generate()
            val candidateRgb = palette.vibrantSwatch?.rgb
                ?: palette.lightVibrantSwatch?.rgb
                ?: palette.dominantSwatch?.rgb

            val clamped = candidateRgb?.let { clampRgbToObsidianAccent(it) }
            cache.put(artworkUri, clamped ?: NO_ACCENT_SENTINEL)
            clamped
        } catch (_: Exception) {
            null
        } finally {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    private fun decodeDownsampledBitmap(artworkUri: String): Bitmap? {
        val uri = runCatching { Uri.parse(artworkUri) }.getOrNull() ?: return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            while (
                (bounds.outWidth / sampleSize) > TARGET_SAMPLE_PX * 2 &&
                (bounds.outHeight / sampleSize) > TARGET_SAMPLE_PX * 2
            ) {
                sampleSize *= 2
            }

            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            }
        }.getOrNull()
    }

    companion object {
        private const val TARGET_SAMPLE_PX = 128
        private const val NO_ACCENT_SENTINEL = 0
        private const val MIN_CHROMATIC_SATURATION = 0.12f

        /**
         * Clamps saturation and lightness so extracted accents preserve WCAG AA contrast
         * on OLED #070709 / #111216 surfaces and dark #070709 primary button labels.
         * Returns null when the source color is nearly greyscale.
         */
        fun clampRgbToObsidianAccent(rgb: Int): Int? {
            val hsl = rgbToHsl(rgb)
            if (hsl[1] < MIN_CHROMATIC_SATURATION) {
                return null
            }
            hsl[1] = hsl[1].coerceIn(0.25f, 0.56f)
            hsl[2] = hsl[2].coerceIn(0.68f, 0.80f)
            return hslToRgb(hsl)
        }

        internal fun rgbToHsl(rgb: Int): FloatArray {
            val r = ((rgb ushr 16) and 0xFF) / 255f
            val g = ((rgb ushr 8) and 0xFF) / 255f
            val b = (rgb and 0xFF) / 255f

            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val delta = max - min
            val l = (max + min) / 2f

            if (delta == 0f) {
                return floatArrayOf(0f, 0f, l)
            }

            val s = delta / (1f - abs(2f * l - 1f))
            var h = when (max) {
                r -> ((g - b) / delta) % 6f
                g -> ((b - r) / delta) + 2f
                else -> ((r - g) / delta) + 4f
            } * 60f
            if (h < 0f) h += 360f

            return floatArrayOf(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
        }

        internal fun hslToRgb(hsl: FloatArray): Int {
            val h = ((hsl[0] % 360f) + 360f) % 360f
            val s = hsl[1].coerceIn(0f, 1f)
            val l = hsl[2].coerceIn(0f, 1f)

            val c = (1f - abs(2f * l - 1f)) * s
            val x = c * (1f - abs((h / 60f) % 2f - 1f))
            val m = l - c / 2f

            val (r1, g1, b1) = when {
                h < 60f -> Triple(c, x, 0f)
                h < 120f -> Triple(x, c, 0f)
                h < 180f -> Triple(0f, c, x)
                h < 240f -> Triple(0f, x, c)
                h < 300f -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }

            val r = ((r1 + m) * 255f).toInt().coerceIn(0, 255)
            val g = ((g1 + m) * 255f).toInt().coerceIn(0, 255)
            val b = ((b1 + m) * 255f).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
}
