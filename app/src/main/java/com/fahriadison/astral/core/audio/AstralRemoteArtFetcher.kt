package com.fahriadison.astral.core.audio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri as AndroidUri
import android.util.LruCache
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
import com.fahriadison.astral.core.source.OnlineSourceRepository
import com.fahriadison.astral.core.source.ResolvedRemoteStream
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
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
    private val onlineSourceRepository: OnlineSourceRepository,
) : Fetcher {

    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val candidates = resolveCandidates(androidUri, onlineSourceRepository)
        if (candidates.isEmpty()) {
            throw IOException("Cover art remote tidak tersedia")
        }
        var lastError: Throwable? = null
        for (candidate in candidates) {
            val result = runCatching { downloadBytes(candidate.url, candidate.headers, MAX_ART_BYTES) }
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

    class Factory(
        private val onlineSourceRepository: OnlineSourceRepository,
    ) : Fetcher.Factory<CoilUri> {
        override fun create(
            data: CoilUri,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher? {
            val scheme = data.scheme.orEmpty()
            val isAstralArt = scheme.equals("astral", ignoreCase = true) &&
                data.authority.equals("art", ignoreCase = true)
            val isHttp = scheme.equals("https", ignoreCase = true) ||
                scheme.equals("http", ignoreCase = true)
            if (!isAstralArt && !isHttp) return null
            val parsed = runCatching { AndroidUri.parse(data.toString()) }.getOrNull() ?: return null
            return AstralRemoteArtFetcher(parsed, options, onlineSourceRepository)
        }
    }

    companion object {
        private const val MAX_ART_BYTES = 8 * 1024 * 1024

        fun resolveCandidates(
            uri: AndroidUri,
            onlineSourceRepository: OnlineSourceRepository?,
        ): List<ResolvedRemoteStream> {
            val scheme = uri.scheme.orEmpty()
            if (scheme.equals("http", ignoreCase = true) || scheme.equals("https", ignoreCase = true)) {
                val primaryUrl = uri.toString()
                return buildList {
                    add(ResolvedRemoteStream(primaryUrl))
                    youtubeThumbnailFallback(primaryUrl)?.let { add(ResolvedRemoteStream(it)) }
                }
            }
            return onlineSourceRepository?.let { repo ->
                runBlocking(Dispatchers.IO) { repo.resolveCoverArtCandidates(uri) }
            }.orEmpty()
        }

        fun fetchRemoteArtBytes(
            uri: AndroidUri,
            onlineSourceRepository: OnlineSourceRepository?,
            maxBytes: Int = MAX_ART_BYTES,
        ): ByteArray? {
            val candidates = resolveCandidates(uri, onlineSourceRepository)
            for (candidate in candidates) {
                val bytes = runCatching {
                    downloadBytes(candidate.url, candidate.headers, maxBytes).first
                }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                    return bytes
                }
            }
            return null
        }

        fun decodeSampledBitmap(
            context: Context,
            onlineSourceRepository: OnlineSourceRepository?,
            artworkUri: String,
            targetPx: Int,
            maxRemoteBytes: Int = MAX_ART_BYTES,
        ): Bitmap? {
            val uri = runCatching { AndroidUri.parse(artworkUri) }.getOrNull() ?: return null
            val scheme = uri.scheme.orEmpty()
            val isRemote = scheme.equals("http", ignoreCase = true) ||
                scheme.equals("https", ignoreCase = true) ||
                (scheme.equals("astral", ignoreCase = true) && uri.authority.equals("art", ignoreCase = true))

            if (isRemote) {
                val bytes = fetchRemoteArtBytes(uri, onlineSourceRepository, maxRemoteBytes) ?: return null
                return decodeSampledBytes(bytes, targetPx)
            }

            return runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

                val opts = BitmapFactory.Options().apply {
                    inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }.getOrNull()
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
            headers: Map<String, String>,
            maxBytes: Int,
        ): Pair<ByteArray, String?> {
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Astral/${com.fahriadison.astral.BuildConfig.VERSION_NAME}")
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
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
                // Guard against Subsonic returning HTTP 200 JSON {"subsonic-response":... code 70}.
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
    private val onlineSourceRepository: OnlineSourceRepository,
) : BitmapLoader {

    private val appContext = context.applicationContext
    private val executor = Executors.newFixedThreadPool(2)
    private val byteCache = LruCache<String, ByteArray>(10)

    override fun supportsMimeType(mimeType: String): Boolean {
        return mimeType.startsWith("image/", ignoreCase = true)
    }

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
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
        executor.execute {
            try {
                val uriText = uri.toString()
                val scheme = uri.scheme.orEmpty()
                val isRemote = scheme.equals("http", ignoreCase = true) ||
                    scheme.equals("https", ignoreCase = true) ||
                    (scheme.equals("astral", ignoreCase = true) && uri.authority.equals("art", ignoreCase = true))

                val bitmap = if (isRemote) {
                    val bytes = byteCache.get(uriText)
                        ?: AstralRemoteArtFetcher.fetchRemoteArtBytes(
                            uri = uri,
                            onlineSourceRepository = onlineSourceRepository,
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
                        onlineSourceRepository = null,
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
