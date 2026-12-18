package com.fahriadison.astral.feature.player

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.fahriadison.astral.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Renders a lightweight 1080x1350 (4:5) aesthetic lyrics card PNG to cache
 * and shares it via Android's FileProvider share sheet.
 * Recycles all transient Bitmaps immediately to stay safe on 4 GB RAM devices.
 */
object LyricsCardRenderer {

    private const val CARD_WIDTH = 1080
    private const val CARD_HEIGHT = 1350
    private const val CACHE_SUBDIR = "shared_lyrics"

    suspend fun renderAndShareLyricsCard(
        context: Context,
        track: Track,
        selectedLines: List<String>,
        accentColorArgb: Int,
        pureBlackTheme: Boolean = false,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanLines = selectedLines.map { it.trim() }.filter { it.isNotEmpty() }.take(4)
            require(cleanLines.isNotEmpty()) { "Pilih minimal 1 baris lirik" }

            val cacheDir = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
            // Keep cache tidy by removing older shared cards.
            cacheDir.listFiles()?.forEach { old ->
                if (old.isFile && old.name.endsWith(".png")) {
                    runCatching { old.delete() }
                }
            }

            val outFile = File(cacheDir, "astral_lyrics_${System.currentTimeMillis()}.png")
            val artworkBitmap = loadSmallArtworkBitmap(context, track.artworkUri)
            val cardBitmap = Bitmap.createBitmap(CARD_WIDTH, CARD_HEIGHT, Bitmap.Config.ARGB_8888)
            try {
                drawCard(
                    bitmap = cardBitmap,
                    track = track,
                    lines = cleanLines,
                    accentColorArgb = accentColorArgb,
                    pureBlackTheme = pureBlackTheme,
                    artwork = artworkBitmap,
                )
                FileOutputStream(outFile).use { fos ->
                    cardBitmap.compress(Bitmap.CompressFormat.PNG, 96, fos)
                }
            } finally {
                artworkBitmap?.recycle()
                cardBitmap.recycle()
            }

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile,
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, "${track.title} — ${track.artist}")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Bagikan Kartu Lirik").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            withContext(Dispatchers.Main) {
                context.startActivity(chooser)
            }
        }
    }

    private fun drawCard(
        bitmap: Bitmap,
        track: Track,
        lines: List<String>,
        accentColorArgb: Int,
        pureBlackTheme: Boolean,
        artwork: Bitmap?,
    ) {
        val canvas = Canvas(bitmap)
        val topBg = if (pureBlackTheme) {
            Color.rgb(12, 12, 16)
        } else {
            blendColor(Color.rgb(14, 16, 24), accentColorArgb, 0.34f)
        }
        val bottomBg = if (pureBlackTheme) {
            Color.BLACK
        } else {
            blendColor(Color.rgb(8, 10, 16), accentColorArgb, 0.14f)
        }

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                CARD_WIDTH.toFloat(),
                CARD_HEIGHT.toFloat(),
                topBg,
                bottomBg,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat(), bgPaint)

        // Subtle inner card surface
        val cardRect = RectF(64f, 64f, CARD_WIDTH - 64f, CARD_HEIGHT - 64f)
        val surfacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (pureBlackTheme) Color.argb(180, 18, 18, 22) else Color.argb(90, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        canvas.drawRoundRect(cardRect, 48f, 48f, surfacePaint)

        // Header: Artwork + Title + Artist
        val artSize = 148f
        val artLeft = 116f
        val artTop = 124f
        val artRect = RectF(artLeft, artTop, artLeft + artSize, artTop + artSize)
        if (artwork != null) {
            val saveCount = canvas.save()
            val clipPath = android.graphics.Path().apply {
                addRoundRect(artRect, 24f, 24f, android.graphics.Path.Direction.CW)
            }
            canvas.clipPath(clipPath)
            canvas.drawBitmap(artwork, null, artRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.restoreToCount(saveCount)
        } else {
            val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = blendColor(Color.rgb(32, 34, 46), accentColorArgb, 0.45f)
            }
            canvas.drawRoundRect(artRect, 24f, 24f, placeholderPaint)
        }

        val textLeft = artLeft + artSize + 36f
        val headerMaxWidth = (CARD_WIDTH - 116f - textLeft).toInt().coerceAtLeast(200)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 44f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(195, 255, 255, 255)
            textSize = 32f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        val titleText = android.text.TextUtils.ellipsize(
            track.title.ifBlank { "Unknown Track" },
            titlePaint,
            headerMaxWidth.toFloat(),
            android.text.TextUtils.TruncateAt.END,
        ).toString()
        val artistText = android.text.TextUtils.ellipsize(
            track.artist.ifBlank { "Unknown Artist" },
            artistPaint,
            headerMaxWidth.toFloat(),
            android.text.TextUtils.TruncateAt.END,
        ).toString()

        canvas.drawText(titleText, textLeft, artTop + 62f, titlePaint)
        canvas.drawText(artistText, textLeft, artTop + 114f, artistPaint)

        // Accent quote bar
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColorArgb
        }
        canvas.drawRoundRect(RectF(116f, 326f, 200f, 336f), 5f, 5f, barPaint)

        // Lyrics body
        val joinedLyrics = lines.joinToString("\n\n")
        val lyricFontSize = when {
            joinedLyrics.length > 180 -> 44f
            joinedLyrics.length > 120 -> 50f
            else -> 58f
        }
        val lyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = lyricFontSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val lyricsWidth = CARD_WIDTH - 232
        val layout = StaticLayout.Builder
            .obtain(joinedLyrics, 0, joinedLyrics.length, lyricPaint, lyricsWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(14f, 1.0f)
            .setIncludePad(false)
            .build()

        val lyricsAreaTop = 380f
        val lyricsAreaHeight = 760f
        val verticalOffset = ((lyricsAreaHeight - layout.height) / 2f).coerceAtLeast(0f)
        canvas.save()
        canvas.translate(116f, lyricsAreaTop + verticalOffset)
        layout.draw(canvas)
        canvas.restore()

        // Footer branding
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(170, 255, 255, 255)
            textSize = 26f
            letterSpacing = 0.18f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val brand = "ASTRAL"
        val bounds = Rect()
        footerPaint.getTextBounds(brand, 0, brand.length, bounds)
        canvas.drawText(brand, 116f, CARD_HEIGHT - 120f, footerPaint)

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColorArgb
        }
        canvas.drawCircle(116f + bounds.width() + 22f, CARD_HEIGHT - 129f, 7f, dotPaint)
    }

    private fun loadSmallArtworkBitmap(context: Context, artworkUri: String?): Bitmap? {
        if (artworkUri.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(artworkUri) }.getOrNull() ?: return null
        if (uri.scheme != "content" && uri.scheme != "file") return null
        return runCatching {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, boundsOpts)
            }
            val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight).coerceAtLeast(1)
            var sample = 1
            while (maxDim / sample > 512) sample *= 2
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            }
        }.getOrNull()
    }

    private fun blendColor(base: Int, tint: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(base) * inv + Color.red(tint) * ratio).toInt().coerceIn(0, 255)
        val g = (Color.green(base) * inv + Color.green(tint) * ratio).toInt().coerceIn(0, 255)
        val b = (Color.blue(base) * inv + Color.blue(tint) * ratio).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }
}
