package com.fahriadison.astral.core.audio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri as AndroidUri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import coil3.ImageLoader
import coil3.Uri as CoilUri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class AstralRemoteArtFetcher(
    private val androidUri: AndroidUri,
    private val options: Options,
) : Fetcher {

    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val candidates = resolveCandidates(androidUri)
        if (candidates.isEmpty()) {
            throw IOException("Cover art remote tidak tersedia")
        }
        var lastError: Throwable? = null
        for (url in candidates) {
            val result = runCatching { downloadBytes(url, MAX_ART_BYTES) }
            val payload = result.getOrNull()
            if (payload != null) {
                val (bytes, mime) = payload
                val buffer = Buffer().apply { write(bytes) }
                return@withContext SourceFetchResult(
                    source = ImageSource(
                        source = buffer,
                        fileSystem = options.fileSystem,
                    ),
                    mimeType = mime,
                    dataSource = DataSource.NETWORK,
                )
            }
            lastError = result.exceptionOrNull()
        }
        throw (lastError ?: IOException("Gagal mengunduh cover art remote"))
    }

    class Factory : Fetcher.Factory<CoilUri> {
        override fun create(
            data: CoilUri,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher? {
            val raw = data.toString()
            if (resolveCandidateUrls(raw).isEmpty()) return null
            val parsed = runCatching { AndroidUri.parse(raw) }.getOrNull() ?: return null
            return AstralRemoteArtFetcher(parsed, options)
        }
    }

    companion object {
        private const val MAX_ART_BYTES = 8 * 1024 * 1024

        fun resolveCandidates(uri: AndroidUri): List<String> =
            resolveCandidateUrls(uri.toString())

        internal fun resolveCandidateUrls(rawUri: String): List<String> {
            val raw = rawUri.trim()
            if (raw.isEmpty()) return emptyList()
            val normalizedUrl = when {
                raw.startsWith("astral://ytmusic/", ignoreCase = true) -> {
                    val videoId = raw.substringBefore('?')
                        .substringBefore('#')
                        .trimEnd('/')
                        .substringAfterLast('/')
                        .takeIf { it.isNotBlank() }
                        ?: return emptyList()
                    return listOf(
                        "https://i.ytimg.com/vi/$videoId/sddefault.jpg",
                        "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                    )
                }
                raw.startsWith("//") -> "https:$raw"
                raw.startsWith("http://", ignoreCase = true) -> "https://${raw.substring(7)}"
                raw.startsWith("https://", ignoreCase = true) -> raw
                else -> return emptyList()
            }
            return buildList {
                add(normalizedUrl)
                youtubeThumbnailFallback(normalizedUrl)?.let(::add)
            }
        }

        fun fetchRemoteArtBytes(
            uri: AndroidUri,
            maxBytes: Int = MAX_ART_BYTES,
        ): ByteArray? {
            val candidates = resolveCandidates(uri)
            for (url in candidates) {
                val bytes = runCatching {
                    downloadBytes(url, maxBytes).first
                }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                    return bytes
                }
            }
            return null
        }

        fun decodeSampledBitmap(
            context: Context,
            artworkUri: String?,
            targetPx: Int,
            maxRemoteBytes: Int = MAX_ART_BYTES,
            fallbackMediaUri: String? = null,
        ): Bitmap? {
            if (!artworkUri.isNullOrBlank()) {
                decodeUriBitmap(context, artworkUri, targetPx, maxRemoteBytes)?.let { return it }
            }
            if (!fallbackMediaUri.isNullOrBlank() && fallbackMediaUri != artworkUri) {
                decodeUriBitmap(context, fallbackMediaUri, targetPx, maxRemoteBytes)?.let { return it }
            }
            return null
        }

        private fun decodeUriBitmap(
            context: Context,
            uriText: String,
            targetPx: Int,
            maxRemoteBytes: Int,
        ): Bitmap? {
            val uri = runCatching { AndroidUri.parse(uriText) }.getOrNull() ?: return null
            val scheme = uri.scheme.orEmpty()
            val isRemote = scheme.equals("http", ignoreCase = true) ||
                scheme.equals("https", ignoreCase = true) ||
                uriText.trimStart().startsWith("//") ||
                (scheme.equals("astral", ignoreCase = true) && uri.host.equals("ytmusic", ignoreCase = true))

            if (isRemote) {
                val bytes = fetchRemoteArtBytes(uri, maxRemoteBytes) ?: return null
                return decodeSampledBytes(bytes, targetPx)
            }

            if (scheme.equals("file", ignoreCase = true) || scheme.isEmpty()) {
                val path = uri.path?.takeIf { it.isNotBlank() }
                if (path != null) {
                    val fileBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(path, fileBounds)
                    if (fileBounds.outWidth > 0 && fileBounds.outHeight > 0) {
                        val fileOpts = BitmapFactory.Options().apply {
                            inSampleSize = computeSampleSize(fileBounds.outWidth, fileBounds.outHeight, targetPx)
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                        BitmapFactory.decodeFile(path, fileOpts)?.let { return it }
                    }
                }
            }

            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, opts)
                    }?.let { return it }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && scheme.equals("content", ignoreCase = true)) {
                val thumb = runCatching {
                    context.contentResolver.loadThumbnail(uri, Size(targetPx * 2, targetPx * 2), null)
                }.getOrNull()
                if (thumb != null) return thumb
            }

            if (scheme.equals("content", ignoreCase = true) || scheme.equals("file", ignoreCase = true)) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    retriever.embeddedPicture?.let { embedded ->
                        return decodeSampledBytes(embedded, targetPx)
                    }
                } catch (_: Throwable) {
                } finally {
                    runCatching { retriever.release() }
                }
            }
            return null
        }

        fun decodeSampledBytes(bytes: ByteArray, targetPx: Int): Bitmap? {
            if (bytes.isEmpty()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }

        private fun computeSampleSize(width: Int, height: Int, targetPx: Int): Int {
            var sampleSize = 1
            while ((width / sampleSize) > targetPx * 2 && (height / sampleSize) > targetPx * 2) {
                sampleSize *= 2
            }
            return sampleSize
        }

        private fun youtubeThumbnailFallback(url: String): String? {
            if (!url.contains("ytimg.com", ignoreCase = true)) return null
            val replaced = url
                .replace("/maxresdefault.", "/hqdefault.")
                .replace("/sddefault.", "/hqdefault.")
                .substringBefore('?')
            return replaced.takeIf { it != url.substringBefore('?') }
        }

        private fun downloadBytes(
            urlString: String,
            maxBytes: Int,
        ): Pair<ByteArray, String?> {
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Astral/${com.fahriadison.astral.BuildConfig.VERSION_NAME}")
            }
            return try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IOException("HTTP $code")
                }
                val rawMime = conn.contentType?.substringBefore(';')?.trim()
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16384)
                var total = 0
                conn.inputStream.use { stream ->
                    while (true) {
                        val read = stream.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > maxBytes) {
                            throw IOException("Artwork melebihi batas ukuran")
                        }
                        out.write(buf, 0, read)
                    }
                }
                val bytes = out.toByteArray()
                if (bytes.isEmpty()) throw IOException("Artwork kosong")
                // Reject JSON error payloads returned with HTTP 200.
                val firstNonSpace = bytes.firstOrNull { it != ' '.code.toByte() && it != '\n'.code.toByte() }
                if (firstNonSpace == '{'.code.toByte() || rawMime?.contains("json", ignoreCase = true) == true) {
                    throw IOException("Respons cover art berupa JSON error")
                }
                bytes to rawMime
            } finally {
                conn.disconnect()
            }
        }
    }
}

@OptIn(UnstableApi::class)
class AstralMediaSessionBitmapLoader(
    context: Context,
) : BitmapLoader {

    private val appContext = context.applicationContext
    private val executor = Executors.newFixedThreadPool(2)
    private val byteCache = LruCache<String, ByteArray>(10)

    override fun supportsMimeType(mimeType: String): Boolean {
        return mimeType.startsWith("image/", ignoreCase = true)
    }

    fun release() {
        executor.shutdownNow()
        byteCache.evictAll()
    }

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
        if (executor.isShutdown) {
            future.setException(IOException("Bitmap loader telah dilepas"))
            return future
        }
        executor.execute {
            try {
                val bitmap = AstralRemoteArtFetcher.decodeSampledBytes(data, SESSION_ART_TARGET_PX)
                    ?: throw IOException("Gagal mendecode artwork notifikasi")
                future.set(bitmap)
            } catch (t: Throwable) {
                future.setException(t)
            }
        }
        return future
    }

    override fun loadBitmap(uri: AndroidUri): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
        if (executor.isShutdown) {
            future.setException(IOException("Bitmap loader telah dilepas"))
            return future
        }
        executor.execute {
            try {
                val uriText = uri.toString()
                val scheme = uri.scheme.orEmpty()
                val isRemote = scheme.equals("http", ignoreCase = true) ||
                    scheme.equals("https", ignoreCase = true) ||
                    (scheme.equals("astral", ignoreCase = true) && uri.authority.equals("ytmusic", ignoreCase = true))

                val bitmap = if (isRemote) {
                    val bytes = byteCache.get(uriText)
                        ?: AstralRemoteArtFetcher.fetchRemoteArtBytes(
                            uri = uri,
                            maxBytes = MAX_SESSION_ART_BYTES,
                        )?.also { fetched ->
                            if (fetched.size <= MAX_SESSION_CACHE_ENTRY_BYTES) {
                                byteCache.put(uriText, fetched)
                            }
                        }
                    bytes?.let { AstralRemoteArtFetcher.decodeSampledBytes(it, SESSION_ART_TARGET_PX) }
                } else {
                    AstralRemoteArtFetcher.decodeSampledBitmap(
                        context = appContext,
                        artworkUri = uriText,
                        targetPx = SESSION_ART_TARGET_PX,
                    )
                } ?: throw IOException("Artwork notifikasi tidak tersedia")

                future.set(bitmap)
            } catch (t: Throwable) {
                future.setException(t)
            }
        }
        return future
    }

    companion object {
        private const val SESSION_ART_TARGET_PX = 512
        private const val MAX_SESSION_ART_BYTES = 4 * 1024 * 1024
        private const val MAX_SESSION_CACHE_ENTRY_BYTES = 1024 * 1024
    }
}
