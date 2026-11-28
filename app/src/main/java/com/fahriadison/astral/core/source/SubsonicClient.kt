package com.fahriadison.astral.core.source

import com.fahriadison.astral.core.database.OnlineTrackEntity
import com.fahriadison.astral.core.model.DecryptedServerCredentials
import com.fahriadison.astral.core.model.OnlineServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

class SubsonicClient {

    private val json = Json { ignoreUnknownKeys = true }
    private val random = SecureRandom()

    suspend fun ping(
        baseUrl: String,
        username: String,
        password: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl)
                ?: throw IllegalArgumentException("URL server harus diawali http:// atau https://")
            val url = buildAuthUrl(cleanBase, "ping.view", username, password, emptyMap())
            val root = getSubsonicResponse(url)
            val version = root["version"]?.jsonPrimitive?.content.orEmpty()
            if (version.isNotEmpty()) "Terhubung (Subsonic v$version)" else "Terhubung"
        }
    }

    suspend fun fetchCatalogTracks(
        server: OnlineServerConfig,
        creds: DecryptedServerCredentials,
    ): Result<List<OnlineTrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(server.baseUrl)
                ?: throw IllegalArgumentException("URL server tidak valid")
            val albumIds = LinkedHashSet<String>()
            var offset = 0
            val pageSize = 200
            while (offset < MAX_ALBUM_FETCH) {
                val url = buildAuthUrl(
                    baseUrl = cleanBase,
                    endpoint = "getAlbumList2.view",
                    username = server.username,
                    password = creds.password,
                    extra = mapOf(
                        "type" to "alphabeticalByName",
                        "size" to pageSize.toString(),
                        "offset" to offset.toString(),
                    ),
                )
                val response = getSubsonicResponse(url)
                val listObj = response["albumList2"] as? JsonObject ?: break
                val albums = listObj["album"].asArray()
                if (albums.isEmpty()) break
                for (albumEl in albums) {
                    val albumObj = albumEl as? JsonObject ?: continue
                    val id = albumObj.str("id")
                    if (id.isNotEmpty()) albumIds.add(id)
                }
                if (albums.size < pageSize) break
                offset += pageSize
            }

            if (albumIds.isEmpty()) return@runCatching emptyList()

            val nowMs = System.currentTimeMillis()
            val semaphore = Semaphore(6)
            val tracks = coroutineScope {
                albumIds.map { albumId ->
                    async {
                        semaphore.withPermit {
                            fetchAlbumTracks(cleanBase, server, creds, albumId, nowMs)
                        }
                    }
                }.awaitAll().flatten()
            }
            tracks.distinctBy { it.id }
        }
    }

    suspend fun searchTracks(
        server: OnlineServerConfig,
        creds: DecryptedServerCredentials,
        query: String,
    ): Result<List<OnlineTrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(server.baseUrl)
                ?: throw IllegalArgumentException("URL server tidak valid")
            val url = buildAuthUrl(
                baseUrl = cleanBase,
                endpoint = "search3.view",
                username = server.username,
                password = creds.password,
                extra = mapOf(
                    "query" to query.trim(),
                    "songCount" to "60",
                    "albumCount" to "10",
                    "artistCount" to "10",
                ),
            )
            val response = getSubsonicResponse(url)
            val resultObj = response["searchResult3"] as? JsonObject ?: return@runCatching emptyList()
            val nowMs = System.currentTimeMillis()
            resultObj["song"].asArray().mapNotNull { el ->
                (el as? JsonObject)?.let { parseSongEntity(server, it, nowMs) }
            }
        }
    }

    fun buildStreamUrl(
        server: OnlineServerConfig,
        creds: DecryptedServerCredentials,
        remoteTrackId: String,
    ): String? {
        val cleanBase = normalizeBaseUrl(server.baseUrl) ?: return null
        return buildAuthUrl(
            baseUrl = cleanBase,
            endpoint = "stream.view",
            username = server.username,
            password = creds.password,
            extra = mapOf("id" to remoteTrackId),
        )
    }

    fun buildCoverArtUrl(
        server: OnlineServerConfig,
        creds: DecryptedServerCredentials,
        coverId: String,
        sizePx: Int = 512,
    ): String? {
        val cleanBase = normalizeBaseUrl(server.baseUrl) ?: return null
        return buildAuthUrl(
            baseUrl = cleanBase,
            endpoint = "getCoverArt.view",
            username = server.username,
            password = creds.password,
            extra = mapOf(
                "id" to coverId,
                "size" to sizePx.toString(),
            ),
        )
    }

    suspend fun lookupSongCoverId(
        server: OnlineServerConfig,
        creds: DecryptedServerCredentials,
        songOrCoverId: String,
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(server.baseUrl) ?: return@runCatching null
            val url = buildAuthUrl(
                baseUrl = cleanBase,
                endpoint = "getSong.view",
                username = server.username,
                password = creds.password,
                extra = mapOf("id" to songOrCoverId),
            )
            val resp = getSubsonicResponse(url)
            val song = resp["song"] as? JsonObject ?: return@runCatching null
            song.str("coverArt").ifBlank { song.str("albumId") }.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun fetchAlbumTracks(
        cleanBase: String,
        server: OnlineServerConfig,
        creds: DecryptedServerCredentials,
        albumId: String,
        nowMs: Long,
    ): List<OnlineTrackEntity> {
        val url = buildAuthUrl(
            baseUrl = cleanBase,
            endpoint = "getAlbum.view",
            username = server.username,
            password = creds.password,
            extra = mapOf("id" to albumId),
        )
        val resp = runCatching { getSubsonicResponse(url) }.getOrNull() ?: return emptyList()
        val albumObj = resp["album"] as? JsonObject ?: return emptyList()
        val fallbackAlbumName = albumObj.str("name").ifBlank { "Unknown Album" }
        val fallbackArtistName = albumObj.str("artist").ifBlank { "Unknown Artist" }
        val fallbackCover = albumObj.str("coverArt")

        return albumObj["song"].asArray().mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            parseSongEntity(
                server = server,
                song = obj,
                nowMs = nowMs,
                fallbackAlbum = fallbackAlbumName,
                fallbackArtist = fallbackArtistName,
                fallbackAlbumId = albumId,
                fallbackCoverId = fallbackCover,
            )
        }
    }

    private fun parseSongEntity(
        server: OnlineServerConfig,
        song: JsonObject,
        nowMs: Long,
        fallbackAlbum: String = "Unknown Album",
        fallbackArtist: String = "Unknown Artist",
        fallbackAlbumId: String = "",
        fallbackCoverId: String = "",
    ): OnlineTrackEntity? {
        val remoteId = song.str("id")
        if (remoteId.isEmpty()) return null
        val title = song.str("title").ifBlank { "Unknown Track" }
        val artist = song.str("artist").ifBlank { fallbackArtist }
        val album = song.str("album").ifBlank { fallbackAlbum }
        val albumId = song.str("albumId").ifBlank { fallbackAlbumId.ifBlank { "${server.id}:$album" } }
        val coverId = song.str("coverArt").ifBlank { fallbackCoverId.ifBlank { remoteId } }
        val durationSec = song["duration"]?.jsonPrimitive?.longOrNull ?: 0L
        val trackNum = song["track"]?.jsonPrimitive?.intOrNull ?: 0
        val sizeBytes = song["size"]?.jsonPrimitive?.longOrNull ?: 0L
        val bitrate = song["bitRate"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
        val sampleRate = song["samplingRate"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
        val bitDepth = song["bitDepth"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
        val channels = song["channelCount"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
        val suffix = song.str("suffix").uppercase(Locale.US)
        val mime = song.str("contentType")

        return OnlineTrackEntity(
            id = "online:${server.id}:$remoteId",
            serverId = server.id,
            serverName = server.name,
            remoteTrackId = remoteId,
            title = title,
            artist = artist,
            album = album,
            albumId = "online:${server.id}:$albumId",
            durationMs = (durationSec * 1000L).coerceAtLeast(0L),
            trackNumber = trackNum.coerceAtLeast(0),
            sizeBytes = sizeBytes.coerceAtLeast(0L),
            mimeType = mime,
            artworkUri = if (coverId.isNotBlank()) "astral://art/${server.id}/$coverId" else null,
            codec = suffix.ifBlank { "STREAM" },
            bitDepth = bitDepth,
            sampleRateHz = sampleRate,
            bitrateKbps = bitrate,
            channelCount = channels,
            cachedAtEpochMs = nowMs,
        )
    }

    private fun getSubsonicResponse(urlString: String): JsonObject {
        val rawBody = executeGet(urlString)
        val parsed = json.parseToJsonElement(rawBody).jsonObject
        val response = parsed["subsonic-response"]?.jsonObject
            ?: throw IllegalStateException("Respons bukan format Subsonic yang valid")
        val status = response.str("status")
        if (!status.equals("ok", ignoreCase = true)) {
            val errObj = response["error"] as? JsonObject
            val code = errObj?.get("code")?.jsonPrimitive?.intOrNull
            val message = errObj?.str("message").orEmpty()
            val detail = when (code) {
                40 -> "Username atau password salah"
                41 -> "Autentikasi token ditolak server (kode 41)"
                50 -> "Pengguna tidak memiliki izin akses"
                else -> message.ifBlank { "Kesalahan server Subsonic (kode ${code ?: -1})" }
            }
            throw IllegalStateException(detail)
        }
        return response
    }

    private fun executeGet(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6_000
            readTimeout = 12_000
            setRequestProperty("User-Agent", "Astral/${com.fahriadison.astral.BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code dari server")
            }
            text
        } finally {
            conn.disconnect()
        }
    }

    private fun buildAuthUrl(
        baseUrl: String,
        endpoint: String,
        username: String,
        password: String,
        extra: Map<String, String>,
    ): String {
        val salt = generateSalt()
        val token = md5HexUtf8(password + salt)
        val params = LinkedHashMap<String, String>().apply {
            put("u", username)
            put("t", token)
            put("s", salt)
            put("v", SUBSONIC_API_VERSION)
            put("c", CLIENT_NAME)
            put("f", "json")
            putAll(extra)
        }
        val query = params.entries.joinToString("&") { (k, v) ->
            "${encodeParam(k)}=${encodeParam(v)}"
        }
        return "$baseUrl/rest/$endpoint?$query"
    }

    private fun generateSalt(): String {
        val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
        return buildString(8) {
            repeat(8) {
                append(alphabet[random.nextInt(alphabet.length)])
            }
        }
    }

    private fun md5HexUtf8(raw: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun encodeParam(raw: String): String = URLEncoder.encode(raw, "UTF-8")

    private fun normalizeBaseUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        val validScheme = trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true)
        return trimmed.takeIf { validScheme && it.length > 8 }
    }

    private fun JsonElement?.asArray(): List<JsonElement> {
        return when (this) {
            is JsonArray -> this
            is JsonObject -> listOf(this)
            else -> emptyList()
        }
    }

    private fun JsonObject.str(key: String): String {
        val prim = this[key] ?: return ""
        return runCatching { prim.jsonPrimitive.content }.getOrDefault("")
    }

    companion object {
        private const val SUBSONIC_API_VERSION = "1.16.1"
        private const val CLIENT_NAME = "Astral"
        private const val MAX_ALBUM_FETCH = 400
    }
}
