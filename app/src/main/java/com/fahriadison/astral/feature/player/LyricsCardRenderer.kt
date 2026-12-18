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

enum class ShareCardFormat(val label: String, val width: Int, val height: Int) {
    CARD_4_5("Kartu 4:5", 1080, 1350),
    STORY_9_16("Story 9:16", 1080, 1920),
}

/**
 * Renders flagship-grade Spotify/Apple-Music-inspired share cards as PNG:
 * 1. Lyrics Card (cover + title + artist + 1–4 lyric lines + Astral badge)
 * 2. Song Card (standalone Spotify-style Now Playing card: big square cover + title +
 *    artist + decorative progress bar + Astral badge — works even without lyrics!)
 *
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
            val outFile = renderToCacheFile(
                context = context,
                track = track,
                selectedLines = selectedLines,
                accentColorArgb = accentColorArgb,
                theme = theme,
                format = ShareCardFormat.CARD_4_5,
                songCardOnly = false,
            )
            launchShareIntent(context, outFile, track, "Bagikan Kartu Lirik")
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
            val outFile = renderToCacheFile(
                context = context,
                track = track,
                selectedLines = selectedLines,
                accentColorArgb = accentColorArgb,
                theme = theme,
                format = ShareCardFormat.CARD_4_5,
                songCardOnly = false,
            )
            saveFileToGallery(context, outFile, track, suffix = "Lyrics")
        }
    }

    suspend fun renderAndShareSongCard(
        context: Context,
        track: Track,
        accentColorArgb: Int,
        theme: LyricsCardTheme = LyricsCardTheme.COVER_COLOR,
        format: ShareCardFormat = ShareCardFormat.STORY_9_16,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val outFile = renderToCacheFile(
                context = context,
                track = track,
                selectedLines = emptyList(),
                accentColorArgb = accentColorArgb,
                theme = theme,
                format = format,
                songCardOnly = true,
            )
            launchShareIntent(context, outFile, track, "Bagikan Kartu Lagu")
        }
    }

    suspend fun renderAndSaveSongCardToGallery(
        context: Context,
        track: Track,
        accentColorArgb: Int,
        theme: LyricsCardTheme = LyricsCardTheme.COVER_COLOR,
        format: ShareCardFormat = ShareCardFormat.STORY_9_16,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val outFile = renderToCacheFile(
                context = context,
                track = track,
                selectedLines = emptyList(),
                accentColorArgb = accentColorArgb,
                theme = theme,
                format = format,
                songCardOnly = true,
            )
            saveFileToGallery(context, outFile, track, suffix = "Card")
        }
    }

    private suspend fun launchShareIntent(
        context: Context,
        outFile: File,
        track: Track,
        chooserTitle: String,
    ) {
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
        val chooser = Intent.createChooser(shareIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        withContext(Dispatchers.Main) {
            context.startActivity(chooser)
        }
    }

    private fun saveFileToGallery(
        context: Context,
        outFile: File,
        track: Track,
        suffix: String,
    ): String {
        val safeTitle = track.title
            .replace(Regex("""[^a-zA-Z0-9._ -]"""), "")
            .trim()
            .take(36)
            .ifBlank { "Astral_$suffix" }
        val fileName = "${safeTitle}_${suffix}_${System.currentTimeMillis()}.png"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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

    private suspend fun renderToCacheFile(
        context: Context,
        track: Track,
        selectedLines: List<String>,
        accentColorArgb: Int,
        theme: LyricsCardTheme,
        format: ShareCardFormat,
        songCardOnly: Boolean,
    ): File {
        val cleanLines = selectedLines.map { it.trim() }.filter { it.isNotEmpty() }.take(4)
        if (!songCardOnly) {
            require(cleanLines.isNotEmpty()) { "Pilih minimal 1 baris lirik" }
        }

        val cacheDir = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
        cacheDir.listFiles()?.forEach { old ->
            if (old.isFile && old.name.endsWith(".png")) {
                runCatching { old.delete() }
            }
        }

        val outFile = File(cacheDir, "astral_card_${System.currentTimeMillis()}.png")
        val targetArtPx = if (songCardOnly) 768 else 512
        val artworkBitmap = AstralRemoteArtFetcher.decodeSampledBitmap(
            context = context,
            artworkUri = track.artworkUri,
            targetPx = targetArtPx,
            maxRemoteBytes = 4 * 1024 * 1024,
        )
        val palette = artworkBitmap?.let { bmp ->
            runCatching { Palette.from(bmp).maximumColorCount(16).generate() }.getOrNull()
        }
        val cardBitmap = Bitmap.createBitmap(format.width, format.height, Bitmap.Config.ARGB_8888)
        try {
            if (songCardOnly) {
                drawSongCard(
                    bitmap = cardBitmap,
                    track = track,
                    accentColorArgb = accentColorArgb,
                    theme = theme,
                    artwork = artworkBitmap,
                    palette = palette,
                )
            } else {
                drawLyricsCard(
                    bitmap = cardBitmap,
                    track = track,
                    lines = cleanLines,
                    accentColorArgb = accentColorArgb,
                    theme = theme,
                    artwork = artworkBitmap,
                    palette = palette,
                )
            }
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

    /**
     * Renders a standalone Spotify-style Now Playing Song Card (no lyrics required):
     * centered floating card with large square album art, title, artist, decorative progress
     * bar, and crisp ASTRAL wordmark.
     */
    private fun drawSongCard(
        bitmap: Bitmap,
        track: Track,
        accentColorArgb: Int,
        theme: LyricsCardTheme,
        artwork: Bitmap?,
        palette: Palette?,
    ) {
        val w = bitmap.width
        val h = bitmap.height
        val canvas = Canvas(bitmap)
        val vibrantRgb = palette?.vibrantSwatch?.rgb
            ?: palette?.dominantSwatch?.rgb
            ?: accentColorArgb
        val darkMutedRgb = palette?.darkMutedSwatch?.rgb
            ?: palette?.darkVibrantSwatch?.rgb
            ?: blendColor(Color.rgb(16, 18, 28), vibrantRgb, 0.35f)

        // 1. Full-bleed background
        drawBackdrop(canvas, w, h, theme, vibrantRgb, darkMutedRgb, accentColorArgb, artwork)

        // 2. Centered floating Spotify-style card
        val cardWidth = 840f
        val artSize = 712f
        val cardPad = (cardWidth - artSize) / 2f // 64f
        val cardHeight = 1096f
        val cardLeft = (w - cardWidth) / 2f
        val cardTop = (h - cardHeight) / 2f
        val cardRect = RectF(cardLeft, cardTop, cardLeft + cardWidth, cardTop + cardHeight)
        val cardRadius = 44f

        // Drop shadow behind floating card
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(115, 0, 0, 0)
        }
        canvas.drawRoundRect(
            RectF(cardRect.left + 4f, cardRect.top + 18f, cardRect.right + 4f, cardRect.bottom + 24f),
            cardRadius,
            cardRadius,
            shadowPaint,
        )

        val cardBaseColor = when (theme) {
            LyricsCardTheme.COVER_COLOR -> tuneSpotifyCardColor(vibrantRgb)
            LyricsCardTheme.BLURRED_COVER -> Color.argb(175, 16, 18, 26)
            LyricsCardTheme.ACCENT_GRADIENT -> Color.argb(165, 15, 17, 26)
            LyricsCardTheme.PURE_OLED -> Color.rgb(18, 18, 22)
        }
        val cardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            if (theme == LyricsCardTheme.COVER_COLOR) {
                val deeper = blendColor(cardBaseColor, Color.BLACK, 0.24f)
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
            color = Color.argb(56, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        canvas.drawRoundRect(cardRect, cardRadius, cardRadius, borderPaint)

        val useDarkInk = theme == LyricsCardTheme.COVER_COLOR && isLightColor(cardBaseColor)
        val primaryInk = if (useDarkInk) Color.rgb(15, 16, 20) else Color.WHITE
        val secondaryInk = if (useDarkInk) Color.argb(190, 15, 16, 20) else Color.argb(205, 255, 255, 255)
        val subtleInk = if (useDarkInk) Color.argb(145, 15, 16, 20) else Color.argb(165, 255, 255, 255)

        // 3. Large square album art (center-cropped, rounded)
        val artRect = RectF(
            cardRect.left + cardPad,
            cardRect.top + cardPad,
            cardRect.left + cardPad + artSize,
            cardRect.top + cardPad + artSize,
        )
        drawRoundedArtwork(canvas, artRect, 28f, artwork, vibrantRgb)

        // 4. Track title & artist
        val textLeft = artRect.left
        val textWidth = artSize
        val titleTop = artRect.bottom + 54f

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
            textSize = 44f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryInk
            textSize = 32f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        val titleText = TextUtils.ellipsize(
            track.title.ifBlank { "Unknown Track" },
            titlePaint,
            textWidth,
            TextUtils.TruncateAt.END,
        ).toString()
        val artistText = TextUtils.ellipsize(
            track.artist.ifBlank { "Unknown Artist" },
            artistPaint,
            textWidth,
            TextUtils.TruncateAt.END,
        ).toString()

        canvas.drawText(titleText, textLeft, titleTop, titlePaint)
        canvas.drawText(artistText, textLeft, titleTop + 48f, artistPaint)

        // 5. Subtle Spotify-style decorative progress bar
        val barTop = titleTop + 86f
        val barHeight = 8f
        val trackBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (useDarkInk) Color.argb(45, 15, 16, 20) else Color.argb(55, 255, 255, 255)
        }
        canvas.drawRoundRect(
            RectF(textLeft, barTop, textLeft + textWidth, barTop + barHeight),
            barHeight / 2f,
            barHeight / 2f,
            trackBarPaint,
        )
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
        }
        val activeWidth = textWidth * 0.38f
        canvas.drawRoundRect(
            RectF(textLeft, barTop, textLeft + activeWidth, barTop + barHeight),
            barHeight / 2f,
            barHeight / 2f,
            fillPaint,
        )
        canvas.drawCircle(textLeft + activeWidth, barTop + barHeight / 2f, 9f, fillPaint)

        // 6. Footer branding inside card (waveform + ASTRAL + optional album)
        val footerY = cardRect.bottom - 48f
        drawAstralFooter(
            canvas = canvas,
            leftX = textLeft,
            rightX = artRect.right,
            baselineY = footerY,
            barColor = if (theme == LyricsCardTheme.COVER_COLOR) primaryInk else accentColorArgb,
            inkColor = subtleInk,
            albumName = track.album,
        )
    }

    private fun drawLyricsCard(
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

        drawBackdrop(canvas, CARD_WIDTH, CARD_HEIGHT, theme, vibrantRgb, darkMutedRgb, accentColorArgb, artwork)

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

        val useDarkInk = theme == LyricsCardTheme.COVER_COLOR && isLightColor(cardBaseColor)
        val primaryInk = if (useDarkInk) Color.rgb(15, 16, 20) else Color.WHITE
        val secondaryInk = if (useDarkInk) Color.argb(185, 15, 16, 20) else Color.argb(200, 255, 255, 255)
        val subtleInk = if (useDarkInk) Color.argb(145, 15, 16, 20) else Color.argb(165, 255, 255, 255)

        val innerPad = 124f
        val artSize = 136f
        val artTop = 128f
        val artRect = RectF(innerPad, artTop, innerPad + artSize, artTop + artSize)
        drawRoundedArtwork(canvas, artRect, 22f, artwork, vibrantRgb)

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

        drawAstralFooter(
            canvas = canvas,
            leftX = innerPad,
            rightX = CARD_WIDTH - innerPad,
            baselineY = CARD_HEIGHT - 128f,
            barColor = if (theme == LyricsCardTheme.COVER_COLOR) primaryInk else accentColorArgb,
            inkColor = subtleInk,
            albumName = track.album,
        )
    }

    private fun drawBackdrop(
        canvas: Canvas,
        width: Int,
        height: Int,
        theme: LyricsCardTheme,
        vibrantRgb: Int,
        darkMutedRgb: Int,
        accentColorArgb: Int,
        artwork: Bitmap?,
    ) {
        when (theme) {
            LyricsCardTheme.COVER_COLOR -> {
                val outerTop = blendColor(Color.rgb(14, 14, 18), vibrantRgb, 0.34f)
                val outerBottom = blendColor(Color.rgb(8, 8, 12), darkMutedRgb, 0.50f)
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, width.toFloat(), height.toFloat(),
                        outerTop, outerBottom, Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
            }
            LyricsCardTheme.BLURRED_COVER -> {
                if (artwork != null) {
                    val blurred = createLightweightBlurredBackdrop(artwork)
                    try {
                        val destRect = RectF(-40f, -40f, width + 40f, height + 40f)
                        canvas.drawBitmap(
                            blurred,
                            null,
                            destRect,
                            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
                        )
                    } finally {
                        if (!blurred.isRecycled) blurred.recycle()
                    }
                    val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(
                            0f, 0f, 0f, height.toFloat(),
                            Color.argb(115, 8, 10, 16),
                            Color.argb(185, 6, 8, 14),
                            Shader.TileMode.CLAMP,
                        )
                    }
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrim)
                } else {
                    val fallback = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(
                            0f, 0f, width.toFloat(), height.toFloat(),
                            blendColor(Color.rgb(18, 20, 30), accentColorArgb, 0.38f),
                            Color.rgb(8, 10, 14),
                            Shader.TileMode.CLAMP,
                        )
                    }
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fallback)
                }
            }
            LyricsCardTheme.ACCENT_GRADIENT -> {
                val topBg = blendColor(Color.rgb(16, 18, 28), accentColorArgb, 0.40f)
                val bottomBg = blendColor(Color.rgb(8, 10, 16), accentColorArgb, 0.14f)
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, width.toFloat(), height.toFloat(),
                        topBg, bottomBg, Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
                val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        width * 0.25f, height * 0.22f, width * 0.8f,
                        Color.argb(72, Color.red(accentColorArgb), Color.green(accentColorArgb), Color.blue(accentColorArgb)),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glow)
            }
            LyricsCardTheme.PURE_OLED -> {
                canvas.drawColor(Color.BLACK)
            }
        }
    }

    private fun drawRoundedArtwork(
        canvas: Canvas,
        artRect: RectF,
        artRadius: Float,
        artwork: Bitmap?,
        vibrantRgb: Int,
    ) {
        val artShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(80, 0, 0, 0)
        }
        canvas.drawRoundRect(
            RectF(artRect.left, artRect.top + 8f, artRect.right, artRect.bottom + 12f),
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
                textSize = artRect.width() * 0.36f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            canvas.drawText("♪", artRect.centerX(), artRect.centerY() + (artRect.width() * 0.12f), notePaint)
        }
    }

    private fun drawAstralFooter(
        canvas: Canvas,
        leftX: Float,
        rightX: Float,
        baselineY: Float,
        barColor: Int,
        inkColor: Int,
        albumName: String,
    ) {
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = barColor }
        val barHeights = floatArrayOf(14f, 26f, 18f)
        var bx = leftX
        for (h in barHeights) {
            canvas.drawRoundRect(
                RectF(bx, baselineY - h - 4f, bx + 6f, baselineY - 4f),
                3f, 3f, barPaint,
            )
            bx += 11f
        }

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            textSize = 25f
            letterSpacing = 0.20f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("ASTRAL", bx + 14f, baselineY - 6f, footerPaint)

        val albumLabel = albumName.trim().takeIf {
            it.isNotEmpty() && !it.equals("Unknown Album", ignoreCase = true)
        }
        if (albumLabel != null) {
            val rightPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = inkColor
                textSize = 23f
                textAlign = Paint.Align.RIGHT
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val ellipsizedAlbum = TextUtils.ellipsize(
                albumLabel,
                rightPaint,
                (rightX - (bx + 180f)).coerceAtLeast(160f),
                TextUtils.TruncateAt.END,
            ).toString()
            canvas.drawText(ellipsizedAlbum, rightX, baselineY - 6f, rightPaint)
        }
    }

    private fun centerCropRect(width: Int, height: Int): Rect {
        val side = minOf(width, height)
        val left = (width - side) / 2
        val top = (height - side) / 2
        return Rect(left, top, left + side, top + side)
    }

    private fun createLightweightBlurredBackdrop(source: Bitmap): Bitmap {
        val small = Bitmap.createScaledBitmap(source, 28, 36, true)
        return Bitmap.createScaledBitmap(small, 140, 180, true).also {
            if (small !== it && !small.isRecycled) small.recycle()
        }
    }

    private fun tuneSpotifyCardColor(rgb: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(rgb, hsv)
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
