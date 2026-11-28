package com.fahriadison.astral.core.source

import android.os.Build
import com.fahriadison.astral.core.database.OnlineTrackEntity
import com.fahriadison.astral.core.model.DecryptedServerCredentials
import com.fahriadison.astral.core.model.OnlineServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class JellyfinAuthResult(
    val userId: String,
    val accessToken: String,
    val statusText: String,
)

data class JellyfinStreamSpec(
    val url: String,
    val headers: Map<String, String>,
)

class JellyfinClient(
    private val deviceId: String = "astral-android-${Build.MODEL.hashCode()}",
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun authenticate(
        baseUrl: String,
        username: String,
        password: String,
    ): Result<JellyfinAuthResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl)
                ?: throw IllegalArgumentException("URL server harus diawali http:// atau https://")
            val body = buildJsonObject {
                put("Username", username)
                put("Pw", password)
            }.toString()
            val raw = executeHttp(
                urlString = "$cleanBase/Users/AuthenticateByName",
                method = "POST",
                headers = buildAuthHeaders(token = null) + ("Content-Type" to "application/json"),
                body = body,
            )
            val root = json.parseToJsonElement(raw).jsonObject
            val token = root.str("AccessToken")
            val userId = (root["User"] as? JsonObject)?.str("Id").orEmpty()
            if (token.isBlank() || userId.isBlank()) {
                throw IllegalStateException("Respons login Jellyfin tidak lengkap")
            }
            JellyfinAuthResult(
                userId = userId,
                accessToken = token,
                statusText = "Terhubung (Jellyfin)",
            )
        }
    }

    suspend fun ping(
        server: OnlineServerConfig,
        creds: DecryptedServerCredentials,
    ): Result<JellyfinAuthResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(server.baseUrl)
                ?: throw IllegalArgumentException("URL server tidak valid")
            val activeToken = creds.token
            val activeUserId = creds.jellyfinUserId.ifBlank { server.jellyfinUserId }
            if (activeToken.isNotBlank() && activeUserId.isNotBlank()) {
                val test = runCatching {
                    executeHttp(
                        urlString = "$cleanBase/Users/$activeUserId",
                        method = "GET",
                        headers = buildAuthHeaders(activeToken),
                    )
                }
                if (test.isSuccess) {
                    return@runCatching JellyfinAuthResult(
                        userId = activeUserId,
                        accessToken = activeToken,
                        statusText = "Terhubung (Jellyfin)",
                    )
                }
            }
            if (creds.password.isNotBlank()) {
                authenticate(cleanBase, server.username, creds.password).getOrThrow()
            } else {
                throw IllegalStateException("Token Jellyfin kedaluwarsa dan password kosong")
            }
        }
    }

    suspend fun fetchCatalogTracks(
        server: OnlineServerConfig,
        creds: DecryptedServerCredentials,
    ): Result<List<OnlineTrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(server.baseUrl)
                ?: throw IllegalArgumentException("URL server tidak valid")
            val userId = creds.jellyfinUserId.ifBlank { server.jellyfinUserId }
            if (userId.isBlank() || creds.token.isBlank()) {
                throw IllegalStateException("Sesi Jellyfin belum terautentikasi")
            }

            val headers = buildAuthHeaders(creds.token)
            val tracks = ArrayList<OnlineTrackEntity>()
            var startIndex = 0
            val pageSize = 250
            val nowMs = System.currentTimeMillis()

            while (startIndex < MAX_CATALOG_ITEMS) {
                val url = "$cleanBase/Users/$userId/Items?" +
                    "Recursive=true&IncludeItemTypes=Audio&StartIndex=$startIndex&Limit=$pageSize" +
                    "&EnableTotalRecordCount=false&Fields=MediaStreams,MediaSources"
                val raw = executeHttp(url, "GET", headers)
                val items = (json.parseToJsonElement(raw).jsonObject["Items"] as? JsonArray) ?: break
                if (items.isEmpty()) break

                for (el in items) {
                    val obj = el as? JsonObject ?: continue
                    parseAudioItem(server, obj, nowMs)?.let(tracks::add)
                }
                if (items.size < pageSize) break
                startIndex += pageSize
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
            val userId = creds.jellyfinUserId.ifBlank { server.jellyfinUserId }
            if (userId.isBlank() || creds.token.isBlank()) return@runCatching emptyList()

            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "$cleanBase/Users/$userId/Items?" +
                "Recursive=true&IncludeItemTypes=Audio&SearchTerm=$encoded&Limit=80" +
                "&EnableTotalRecordCount=false&Fields=MediaStreams,MediaSources"
            val raw = executeHttp(url, "GET", buildAuthHeaders(creds.token))
            val items = (json.parseToJsonElement(raw).jsonObject["Items"] as? JsonArray) ?: return@runCatching emptyList()
            val nowMs = System.currentTimeMillis()
            items.mapNotNull { el ->
                (el as? JsonObject)?.let { parseAudioItem(server, it, nowMs) }
            }
        }
    }

    fun buildStreamRequest(
        server: OnlineServerConfig,
        creds: DecryptedServerCredentials,
        remoteTrackId: String,
    ): JellyfinStreamSpec? {
        val cleanBase = normalizeBaseUrl(server.baseUrl) ?: return null
        val userId = creds.jellyfinUserId.ifBlank { server.jellyfinUserId }
        if (creds.token.isBlank() || userId.isBlank()) return null

        val url = "$cleanBase/Audio/$remoteTrackId/universal?" +
            "UserId=${encodeParam(userId)}" +
            "&DeviceId=${encodeParam(deviceId)}" +
            "&MaxStreamingBitrate=140000000" +
            "&Container=${encodeParam("opus,webm|opus,mp3,aac,m4a|aac,m4a|alac,flac,wav,ogg")}" +
            "&AudioCodec=${encodeParam("aac,mp3,opus,flac")}"

        return JellyfinStreamSpec(
            url = url,
            headers = buildMediaHeaders(creds.token),
        )
    }

    fun buildCoverArtRequest(
        server: OnlineServerConfig,
        creds: DecryptedServerCredentials,
        itemId: String,
        maxWidth: Int = 512,
    ): JellyfinStreamSpec? {
        val cleanBase = normalizeBaseUrl(server.baseUrl) ?: return null
        if (creds.token.isBlank()) return null
        val url = "$cleanBase/Items/$itemId/Images/Primary?maxWidth=$maxWidth&quality=90"
        return JellyfinStreamSpec(
            url = url,
            headers = buildMediaHeaders(creds.token),
        )
    }

    private fun parseAudioItem(
        server: OnlineServerConfig,
        item: JsonObject,
        nowMs: Long,
    ): OnlineTrackEntity? {
        val itemId = item.str("Id")
        if (itemId.isEmpty()) return null
        val title = item.str("Name").ifBlank { "Unknown Track" }
        val artistsArr = item["Artists"] as? JsonArray
        val firstArtist = artistsArr?.firstOrNull()?.jsonPrimitive?.content.orEmpty()
        val artist = item.str("AlbumArtist").ifBlank { firstArtist }.ifBlank { "Unknown Artist" }
        val album = item.str("Album").ifBlank { "Unknown Album" }
        val albumId = item.str("AlbumId").ifBlank { "${server.id}:$album" }
        val trackNum = item["IndexNumber"]?.jsonPrimitive?.intOrNull ?: 0
        val ticks = item["RunTimeTicks"]?.jsonPrimitive?.longOrNull ?: 0L
        val durationMs = (ticks / 10_000L).coerceAtLeast(0L)

        val mediaSources = item["MediaSources"] as? JsonArray
        val firstSource = mediaSources?.firstOrNull() as? JsonObject
        val sizeBytes = firstSource?.get("Size")?.jsonPrimitive?.longOrNull ?: 0L
        val container = firstSource?.str("Container").orEmpty()

        val streams = (firstSource?.get("MediaStreams") as? JsonArray)
            ?: (item["MediaStreams"] as? JsonArray)
        val audioStream = streams
            ?.mapNotNull { it as? JsonObject }
            ?.firstOrNull { it.str("Type").equals("Audio", ignoreCase = true) }

        val codec = audioStream?.str("Codec")
            ?.takeIf { it.isNotBlank() }
            ?.uppercase(Locale.US)
            ?: container.uppercase(Locale.US).ifBlank { "STREAM" }
        val sampleRate = audioStream?.get("SampleRate")?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
        val bitrateKbps = audioStream?.get("BitRate")?.jsonPrimitive?.intOrNull
            ?.let { it / 1000 }
            ?.takeIf { it > 0 }
        val bitDepth = audioStream?.get("BitDepth")?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
        val channels = audioStream?.get("Channels")?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }

        val imageTags = item["ImageTags"] as? JsonObject
        val hasPrimaryTag = imageTags?.str("Primary")?.isNotBlank() == true
        val hasAlbumArt = item.str("AlbumPrimaryImageTag").isNotBlank()
        val coverTargetId = when {
            hasPrimaryTag -> itemId
            hasAlbumArt && albumId.isNotBlank() && !albumId.startsWith("${server.id}:") -> albumId
            else -> null
        }

        return OnlineTrackEntity(
            id = "online:${server.id}:$itemId",
            serverId = server.id,
            serverName = server.name,
            remoteTrackId = itemId,
            title = title,
            artist = artist,
            album = album,
            albumId = "online:${server.id}:$albumId",
            durationMs = durationMs,
            trackNumber = trackNum.coerceAtLeast(0),
            sizeBytes = sizeBytes.coerceAtLeast(0L),
            mimeType = container.lowercase(Locale.US).let { ext ->
                if (ext.isNotBlank()) "audio/$ext" else "audio/*"
            },
            artworkUri = coverTargetId?.let { "astral://art/${server.id}/$it" },
            codec = codec,
            bitDepth = bitDepth,
            sampleRateHz = sampleRate,
            bitrateKbps = bitrateKbps,
            channelCount = channels,
            cachedAtEpochMs = nowMs,
        )
    }

    private fun buildEmbyAuthValue(token: String?): String {
        val deviceName = (Build.MODEL ?: "Android").replace("\"", "").take(48)
        return buildString {
            append("MediaBrowser Client=\"Astral\", Device=\"")
            append(deviceName)
            append("\", DeviceId=\"")
            append(deviceId)
            append("\", Version=\"")
            append(com.fahriadison.astral.BuildConfig.VERSION_NAME)
            append('"')
            if (!token.isNullOrBlank()) {
                append(", Token=\"")
                append(token)
                append('"')
            }
        }
    }

    private fun buildAuthHeaders(token: String?): Map<String, String> {
        val headerVal = buildEmbyAuthValue(token)
        return mapOf(
            "Authorization" to headerVal,
            "X-Emby-Authorization" to headerVal,
            "Accept" to "application/json",
        )
    }

    private fun buildMediaHeaders(token: String): Map<String, String> {
        val headerVal = buildEmbyAuthValue(token)
        return mapOf(
            "Authorization" to headerVal,
            "X-Emby-Authorization" to headerVal,
        )
    }

    private fun executeHttp(
        urlString: String,
        method: String,
        headers: Map<String, String>,
        body: String? = null,
    ): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 6_000
            readTimeout = 12_000
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
            }
        }
        return try {
            if (body != null) {
                conn.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code == 401) {
                throw IllegalStateException("Autentikasi Jellyfin ditolak (401)")
            }
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code dari Jellyfin")
            }
            text
        } finally {
            conn.disconnect()
        }
    }

    private fun encodeParam(raw: String): String = URLEncoder.encode(raw, "UTF-8")

    private fun normalizeBaseUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        val validScheme = trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true)
        return trimmed.takeIf { validScheme && it.length > 8 }
    }

    private fun JsonObject.str(key: String): String {
        val prim = this[key] ?: return ""
        return runCatching { prim.jsonPrimitive.content }.getOrDefault("")
    }

    companion object {
        private const val MAX_CATALOG_ITEMS = 1_500
    }
}
