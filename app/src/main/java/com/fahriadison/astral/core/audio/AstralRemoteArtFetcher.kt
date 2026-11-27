package com.fahriadison.astral.core.audio

import android.net.Uri as AndroidUri
import coil3.ImageLoader
import coil3.Uri as CoilUri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.fahriadison.astral.core.source.OnlineSourceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class AstralRemoteArtFetcher(
    private val androidUri: AndroidUri,
    private val options: Options,
    private val onlineSourceRepository: OnlineSourceRepository,
) : Fetcher {

    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val candidates = onlineSourceRepository.resolveCoverArtCandidates(androidUri)
        if (candidates.isEmpty()) {
            throw IOException("Cover art remote tidak tersedia")
        }

        var lastError: Throwable? = null
        for (candidate in candidates) {
            val result = runCatching { downloadBytes(candidate.url, candidate.headers) }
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

    private fun downloadBytes(
        urlString: String,
        headers: Map<String, String>,
    ): Pair<ByteArray, String?> {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5_000
            readTimeout = 8_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Astral/0.4.0")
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
                    if (total > MAX_ART_BYTES) {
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

    class Factory(
        private val onlineSourceRepository: OnlineSourceRepository,
    ) : Fetcher.Factory<CoilUri> {
        override fun create(
            data: CoilUri,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher? {
            if (!data.scheme.equals("astral", ignoreCase = true)) return null
            if (!data.authority.equals("art", ignoreCase = true)) return null
            val parsed = runCatching { AndroidUri.parse(data.toString()) }.getOrNull() ?: return null
            return AstralRemoteArtFetcher(parsed, options, onlineSourceRepository)
        }
    }

    companion object {
        private const val MAX_ART_BYTES = 8 * 1024 * 1024
    }
}
