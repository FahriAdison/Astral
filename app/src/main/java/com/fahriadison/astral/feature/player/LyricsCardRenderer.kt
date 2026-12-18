package com.fahriadison.astral.feature.player

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.palette.graphics.Palette
import com.fahriadison.astral.core.audio.AstralRemoteArtFetcher
import com.fahriadison.astral.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

enum class LyricsCardTheme(val label: String) {
    COVER_COLOR("Warna Cover"),
    BLURRED_COVER("Blur Cover"),
    ACCENT_GRADIENT("Gradasi"),
    PURE_OLED("Pure OLED"),
}

/**
 * Renders a flagship-grade 1080x1350 (4:5) Spotify/Apple-Music-inspired lyrics card PNG.
 * Loads both local (`content://`/`file://`) and remote YouTube Music (`https://`) artworks
 * via `AstralRemoteArtFetcher.decodeSampledBitmap` and recycles all transient Bitmaps
 * immediately for 4 GB RAM safety.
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
        theme: LyricsCardTheme = LyricsCardTheme.COVER_COLOR,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val outFile = renderToCacheFile(context, track, selectedLines, accentColorArgb, theme)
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

    suspend fun renderAndSaveToGallery(
        context: Context,
        track: Track,
        selectedLines: List<String>,
        accentColorArgb: Int,
        theme: LyricsCardTheme = LyricsCardTheme.COVER_COLOR,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val outFile = renderToCacheFile(context, track, selectedLines, accentColorArgb, theme)
            val safeTitle = track.title
                .replace(Regex("""[^a-zA-Z0-9._ -]"""), "")
                .trim()
                .take(36)
                .ifBlank { "Astral_Lyrics" }
            val fileName = "${safeTitle}_${System.currentTimeMillis()}.png"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Astral")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val itemUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Gagal membuat berkas di Galeri")
                resolver.openOutputStream(itemUri)?.use { out ->
                    outFile.inputStream().use { inp -> inp.copyTo(out) }
                } ?: error("Gagal menulis gambar ke Galeri")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
                "Disimpan ke Pictures/Astral/$fileName"
            } else {
                @Suppress("DEPRECATION")
                val picturesDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "Astral",
                ).apply { mkdirs() }
                val dest = File(picturesDir, fileName)
                outFile.copyTo(dest, overwrite = true)
                "Disimpan ke Pictures/Astral/$fileName"
            }
        }
    }

    private suspend fun renderToCacheFile(
        context: Context,
        track: Track,
        selectedLines: List<String>,
        accentColorArgb: Int,
        theme: LyricsCardTheme,
    ): File {
        val cleanLines = selectedLines.map { it.trim() }.filter { it.isNotEmpty() }.take(4)
        require(cleanLines.isNotEmpty()) { "Pilih minimal 1 baris lirik" }

        val cacheDir = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
        cacheDir.listFiles()?.forEach { old ->
            if (old.isFile && old.name.endsWith(".png")) {
                runCatching { old.delete() }
            }
        }

        val outFile = File(cacheDir, "astral_lyrics_${System.currentTimeMillis()}.png")
        val artworkBitmap = AstralRemoteArtFetcher.decodeSampledBitmap(
            context = context,
            artworkUri = track.artworkUri,
            targetPx = 512,
            maxRemoteBytes = 4 * 1024 * 1024,
        )
        val palette = artworkBitmap?.let { bmp ->
            runCatching { Palette.from(bmp).maximumColorCount(16).generate() }.getOrNull()
        }
        val cardBitmap = Bitmap.createBitmap(CARD_WIDTH, CARD_HEIGHT, Bitmap.Config.ARGB_8888)
        try {
            drawCard(
                bitmap = cardBitmap,
                track = track,
                lines = cleanLines,
                accentColorArgb = accentColorArgb,
                theme = theme,
                artwork = artworkBitmap,
                palette = palette,
            )
            FileOutputStream(outFile).use { fos ->
                cardBitmap.compress(Bitmap.CompressFormat.PNG, 96, fos)
            }
        } finally {
            if (artworkBitmap != null && !artworkBitmap.isRecycled) {
                artworkBitmap.recycle()
            }
            if (!cardBitmap.isRecycled) {
                cardBitmap.recycle()
            }
        }
        return outFile
    }

    private fun drawCard(
        bitmap: Bitmap,
        track: Track,
        lines: List<String>,
        accentColorArgb: Int,
        theme: LyricsCardTheme,
        artwork: Bitmap?,
        palette: Palette?,
    ) {
        val canvas = Canvas(bitmap)
        val vibrantRgb = palette?.vibrantSwatch?.rgb
            ?: palette?.dominantSwatch?.rgb
            ?: accentColorArgb
        val darkMutedRgb = palette?.darkMutedSwatch?.rgb
            ?: palette?.darkVibrantSwatch?.rgb
            ?: blendColor(Color.rgb(16, 18, 28), vibrantRgb, 0.35f)

        // 1. Full-bleed outer backdrop
        when (theme) {
            LyricsCardTheme.COVER_COLOR -> {
                val outerTop = blendColor(Color.rgb(14, 14, 18), vibrantRgb, 0.28f)
                val outerBottom = blendColor(Color.rgb(8, 8, 12), darkMutedRgb, 0.45f)
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat(),
                        outerTop, outerBottom, Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat(), bgPaint)
            }
            LyricsCardTheme.BLURRED_COVER -> {
                if (artwork != null) {
                    val blurred = createLightweightBlurredBackdrop(artwork)
                    try {
                        val destRect = RectF(-40f, -40f, CARD_WIDTH + 40f, CARD_HEIGHT + 40f)
                        canvas.drawBitmap(
                            blurred,
                            null,
                            destRect,
                            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
                        )
                    } finally {
                        if (!blurred.isRecycled) blurred.recycle()
                    }
                    // Dark frosted scrim for crisp contrast
                    val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(
                            0f, 0f, 0f, CARD_HEIGHT.toFloat(),
                            Color.argb(120, 8, 10, 16),
                            Color.argb(185, 6, 8, 14),
                            Shader.TileMode.CLAMP,
                        )
                    }
                    canvas.drawRect(0f, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat(), scrim)
                } else {
                    val fallback = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(
                            0f, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat(),
                            blendColor(Color.rgb(18, 20, 30), accentColorArgb, 0.38f),
                            Color.rgb(8, 10, 14),
                            Shader.TileMode.CLAMP,
                        )
                    }
                    canvas.drawRect(0f, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat(), fallback)
                }
            }
            LyricsCardTheme.ACCENT_GRADIENT -> {
                val topBg = blendColor(Color.rgb(16, 18, 28), accentColorArgb, 0.40f)
                val bottomBg = blendColor(Color.rgb(8, 10, 16), accentColorArgb, 0.14f)
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat(),
                        topBg, bottomBg, Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat(), bgPaint)
                val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        CARD_WIDTH * 0.25f, CARD_HEIGHT * 0.2f, CARD_WIDTH * 0.75f,
                        Color.argb(72, Color.red(accentColorArgb), Color.green(accentColorArgb), Color.blue(accentColorArgb)),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, CARD_WIDTH.toFloat(), CARD_HEIGHT.toFloat(), glow)
            }
            LyricsCardTheme.PURE_OLED -> {
                canvas.drawColor(Color.BLACK)
            }
        }

        // 2. Inner Spotify-style card container
        val cardMargin = 68f
        val cardRect = RectF(cardMargin, cardMargin, CARD_WIDTH - cardMargin, CARD_HEIGHT - cardMargin)
        val cardRadius = 46f

        val cardBaseColor = when (theme) {
            LyricsCardTheme.COVER_COLOR -> tuneSpotifyCardColor(vibrantRgb)
            LyricsCardTheme.BLURRED_COVER -> Color.argb(150, 14, 16, 24)
            LyricsCardTheme.ACCENT_GRADIENT -> Color.argb(110, 12, 14, 22)
            LyricsCardTheme.PURE_OLED -> Color.rgb(16, 16, 20)
        }

        val cardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            if (theme == LyricsCardTheme.COVER_COLOR) {
                val deeper = blendColor(cardBaseColor, Color.BLACK, 0.22f)
                shader = LinearGradient(
                    cardRect.left, cardRect.top, cardRect.right, cardRect.bottom,
                    cardBaseColor, deeper, Shader.TileMode.CLAMP,
                )
            } else {
                color = cardBaseColor
            }
        }
        canvas.drawRoundRect(cardRect, cardRadius, cardRadius, cardFillPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = when (theme) {
                LyricsCardTheme.COVER_COLOR -> Color.argb(42, 255, 255, 255)
                LyricsCardTheme.BLURRED_COVER -> Color.argb(70, 255, 255, 255)
                LyricsCardTheme.ACCENT_GRADIENT -> Color.argb(55, 255, 255, 255)
                LyricsCardTheme.PURE_OLED -> Color.argb(38, 255, 255, 255)
            }
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        canvas.drawRoundRect(cardRect, cardRadius, cardRadius, borderPaint)

        // Contrast-aware ink colors (for bright cover art colors in COVER_COLOR mode)
        val useDarkInk = theme == LyricsCardTheme.COVER_COLOR && isLightColor(cardBaseColor)
        val primaryInk = if (useDarkInk) Color.rgb(15, 16, 20) else Color.WHITE
        val secondaryInk = if (useDarkInk) Color.argb(185, 15, 16, 20) else Color.argb(200, 255, 255, 255)
        val subtleInk = if (useDarkInk) Color.argb(145, 15, 16, 20) else Color.argb(165, 255, 255, 255)

        // 3. Header: Crisp Album Art + Title + Artist
        val innerPad = 124f
        val artSize = 136f
        val artTop = 128f
        val artRect = RectF(innerPad, artTop, innerPad + artSize, artTop + artSize)
        val artRadius = 22f

        // Soft shadow behind cover art
        val artShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(75, 0, 0, 0)
        }
        canvas.drawRoundRect(
            RectF(artRect.left, artRect.top + 6f, artRect.right, artRect.bottom + 8f),
            artRadius,
            artRadius,
            artShadowPaint,
        )

        if (artwork != null) {
            val saveCount = canvas.save()
            val clipPath = Path().apply {
                addRoundRect(artRect, artRadius, artRadius, Path.Direction.CW)
            }
            canvas.clipPath(clipPath)
            // Center-crop square draw so wide YouTube 16:9 thumbnails fill cleanly without stretching
            val srcRect = centerCropRect(artwork.width, artwork.height)
            canvas.drawBitmap(
                artwork,
                srcRect,
                artRect,
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
            )
            canvas.restoreToCount(saveCount)
            val artStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(55, 255, 255, 255)
                style = Paint.Style.STROKE
                strokeWidth = 2f
            }
            canvas.drawRoundRect(artRect, artRadius, artRadius, artStroke)
        } else {
            val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = blendColor(Color.rgb(34, 38, 52), vibrantRgb, 0.45f)
            }
            canvas.drawRoundRect(artRect, artRadius, artRadius, placeholderPaint)
            val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(200, 255, 255, 255)
                textSize = 56f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            canvas.drawText("♪", artRect.centerX(), artRect.centerY() + 20f, notePaint)
        }

        val textLeft = artRect.right + 32f
        val headerMaxWidth = (CARD_WIDTH - innerPad - textLeft).coerceAtLeast(200f)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
            textSize = 40f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryInk
            textSize = 30f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        val titleText = TextUtils.ellipsize(
            track.title.ifBlank { "Unknown Track" },
            titlePaint,
            headerMaxWidth,
            TextUtils.TruncateAt.END,
        ).toString()
        val artistText = TextUtils.ellipsize(
            track.artist.ifBlank { "Unknown Artist" },
            artistPaint,
            headerMaxWidth,
            TextUtils.TruncateAt.END,
        ).toString()

        canvas.drawText(titleText, textLeft, artTop + 56f, titlePaint)
        canvas.drawText(artistText, textLeft, artTop + 104f, artistPaint)

        // 4. Lyrics body (Spotify-style bold editorial rhythm)
        val joinedLyrics = lines.joinToString("\n\n")
        val lyricFontSize = when {
            joinedLyrics.length > 200 -> 42f
            joinedLyrics.length > 140 -> 48f
            joinedLyrics.length > 85 -> 54f
            else -> 62f
        }
        val lyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
            textSize = lyricFontSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val lyricsWidth = (CARD_WIDTH - innerPad * 2).toInt()
        val layout = StaticLayout.Builder
            .obtain(joinedLyrics, 0, joinedLyrics.length, lyricPaint, lyricsWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(10f, 1.06f)
            .setIncludePad(false)
            .build()

        val lyricsAreaTop = 320f
        val lyricsAreaHeight = 820f
        val verticalOffset = ((lyricsAreaHeight - layout.height) / 2f).coerceAtLeast(0f)
        canvas.save()
        canvas.translate(innerPad, lyricsAreaTop + verticalOffset)
        layout.draw(canvas)
        canvas.restore()

        // 5. Minimal footer branding + waveform bars
        val footerY = CARD_HEIGHT - 128f
        val barColor = if (theme == LyricsCardTheme.COVER_COLOR) primaryInk else accentColorArgb
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = barColor }
        val barHeights = floatArrayOf(14f, 26f, 18f)
        var bx = innerPad
        for (h in barHeights) {
            canvas.drawRoundRect(
                RectF(bx, footerY - h - 4f, bx + 6f, footerY - 4f),
                3f, 3f, barPaint,
            )
            bx += 11f
        }

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subtleInk
            textSize = 25f
            letterSpacing = 0.20f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("ASTRAL", bx + 14f, footerY - 6f, footerPaint)

        val albumLabel = track.album.trim().takeIf { it.isNotEmpty() && !it.equals("Unknown Album", ignoreCase = true) }
        if (albumLabel != null) {
            val rightPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = subtleInk
                textSize = 23f
                textAlign = Paint.Align.RIGHT
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val ellipsizedAlbum = TextUtils.ellipsize(
                albumLabel,
                rightPaint,
                420f,
                TextUtils.TruncateAt.END,
            ).toString()
            canvas.drawText(ellipsizedAlbum, CARD_WIDTH - innerPad, footerY - 6f, rightPaint)
        }
    }

    private fun centerCropRect(width: Int, height: Int): Rect {
        val side = minOf(width, height)
        val left = (width - side) / 2
        val top = (height - side) / 2
        return Rect(left, top, left + side, top + side)
    }

    /**
     * Ultra-lightweight smooth blur for 4 GB RAM devices: downscales to 28px and lets
     * bilinear filtering smooth it out when drawn full-bleed. Zero RenderScript needed.
     */
    private fun createLightweightBlurredBackdrop(source: Bitmap): Bitmap {
        val small = Bitmap.createScaledBitmap(source, 28, 36, true)
        return Bitmap.createScaledBitmap(small, 140, 180, true).also {
            if (small !== it && !small.isRecycled) small.recycle()
        }
    }

    private fun tuneSpotifyCardColor(rgb: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(rgb, hsv)
        // Keep rich Spotify-like color punch while preventing overly washed-out or muddy cards
        hsv[1] = hsv[1].coerceIn(0.32f, 0.74f)
        hsv[2] = hsv[2].coerceIn(0.28f, 0.62f)
        return Color.HSVToColor(hsv)
    }

    private fun isLightColor(rgb: Int): Boolean {
        val lum = (0.299 * Color.red(rgb) + 0.587 * Color.green(rgb) + 0.114 * Color.blue(rgb)) / 255.0
        return lum > 0.68
    }

    private fun blendColor(base: Int, tint: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(base) * inv + Color.red(tint) * ratio).toInt().coerceIn(0, 255)
        val g = (Color.green(base) * inv + Color.green(tint) * ratio).toInt().coerceIn(0, 255)
        val b = (Color.blue(base) * inv + Color.blue(tint) * ratio).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }
}
