package com.fahriadison.astral.core.source

import com.fahriadison.astral.core.model.StreamAudioQuality
import com.fahriadison.astral.core.model.YtResolvedStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class InnerTubeClient {

    private data class PlayerProfile(
        val id: String,
        val clientId: String,
        val clientName: String,
        val clientVersion: String?,
        val userAgent: String,
        val origin: String?,
        val endpointHost: String,
        val includeSts: Boolean = false,
        val thirdPartyEmbedUrl: String? = null,
        val extraClientFields: Map<String, JsonPrimitive> = emptyMap(),
    ) {
        fun resolveVersion(liveWebRemixVersion: String): String =
            clientVersion ?: liveWebRemixVersion

        // Native device clients reject media requests carrying browser Origin/Referer headers.
        fun mediaHeaders(): Map<String, String> = buildMap {
            put("User-Agent", userAgent)
            origin?.let {
                put("Origin", it)
                put("Referer", "$it/")
            }
        }
    }

    internal data class AudioCandidate(
        val url: String,
        val itag: Int,
        val mimeType: String,
        val codec: String,
        val isOpus: Boolean,
        val isM4a: Boolean,
        val bitrateKbps: Int,
        val sampleRateHz: Int?,
        val channelCount: Int?,
        val contentLength: Long?,
    )

    private data class CachedStream(
        val stream: YtResolvedStream,
        val expiresAtMs: Long,
    )

    private data class CachedSession(
        val visitorData: String?,
        val webRemixVersion: String,
        val signatureTimestamp: Int?,
    )

    private val json: Json by lazy { Json { ignoreUnknownKeys = true } }
    private val sessionMutex = Mutex()
    private val streamCache = ConcurrentHashMap<String, CachedStream>()

    @Volatile
    private var cachedSession: CachedSession? = null

    fun getCachedAudioStream(
        videoId: String,
        quality: StreamAudioQuality,
    ): YtResolvedStream? {
        val cacheKey = "$videoId:${quality.name}"
        val nowMs = System.currentTimeMillis()
        return streamCache[cacheKey]?.takeIf { it.expiresAtMs > nowMs }?.stream
    }

    fun evictVideoStream(videoId: String) {
        if (videoId.isBlank()) return
        val prefix = "$videoId:"
        streamCache.keys.removeAll { it.startsWith(prefix) }
    }

    fun clearStreamCache() {
        streamCache.clear()
    }

    suspend fun browse(
        browseId: String? = null,
        params: String? = null,
        continuation: String? = null,
    ): JsonObject = withContext(Dispatchers.IO) {
        val session = ensureSessionContext(needSts = false)
        val query = if (!continuation.isNullOrBlank()) {
            mapOf("ctoken" to continuation, "continuation" to continuation, "type" to "next")
        } else {
            emptyMap()
        }
        postWebRemix("browse", session, includeGl = true, queryParams = query) {
            if (!continuation.isNullOrBlank()) {
                put("continuation", continuation)
            } else {
                browseId?.let { put("browseId", it) }
                params?.let { put("params", it) }
            }
        }
    }

    suspend fun search(
        queryText: String,
        params: String? = null,
        continuation: String? = null,
    ): JsonObject = withContext(Dispatchers.IO) {
        val session = ensureSessionContext(needSts = false)
        val query = if (!continuation.isNullOrBlank()) {
            mapOf("ctoken" to continuation, "continuation" to continuation, "type" to "next")
        } else {
            emptyMap()
        }
        // Omitting gl on search lets YouTube weight results by listener connection IP.
        postWebRemix("search", session, includeGl = false, queryParams = query) {
            if (!continuation.isNullOrBlank()) {
                put("continuation", continuation)
            } else {
                put("query", queryText)
                params?.let { put("params", it) }
            }
        }
    }

    suspend fun next(
        videoId: String? = null,
        playlistId: String? = null,
        params: String? = null,
    ): JsonObject = withContext(Dispatchers.IO) {
        val session = ensureSessionContext(needSts = false)
        postWebRemix("next", session, includeGl = true) {
            videoId?.let { put("videoId", it) }
            val resolvedPlaylist = playlistId ?: videoId?.let { "RDAMVM$it" }
            resolvedPlaylist?.let { put("playlistId", it) }
            params?.let { put("params", it) }
            put("isAudioOnly", true)
        }
    }

    suspend fun resolveAudioStream(
        videoId: String,
        quality: StreamAudioQuality,
    ): Result<YtResolvedStream> = withContext(Dispatchers.IO) {
        runCatching {
            val cacheKey = "$videoId:${quality.name}"
            val nowMs = System.currentTimeMillis()
            streamCache[cacheKey]?.takeIf { it.expiresAtMs > nowMs }?.let { return@runCatching it.stream }

            val session = ensureSessionContext(needSts = true)
            var lastFailureReason: String? = null

            for (profile in PLAYER_PROFILES) {
                val playerJson = try {
                    callPlayer(videoId, profile, session)
                } catch (err: kotlinx.coroutines.CancellationException) {
                    throw err
                } catch (err: Exception) {
                    lastFailureReason = err.message
                    continue
                }

                val statusObj = playerJson["playabilityStatus"] as? JsonObject
                val status = statusObj.str("status")
                val reason = extractPlayabilityReason(statusObj)
                if (!status.equals("OK", ignoreCase = true) && !reason.isNullOrBlank()) {
                    lastFailureReason = reason
                }

                val candidates = extractCandidates(playerJson)
                if (candidates.isEmpty()) {
                    continue
                }

                val ranked = rankCandidatesForQuality(candidates, quality)
                val mediaHeaders = profile.mediaHeaders()

                for (candidate in ranked) {
                    if (probeStreamUrl(candidate.url, mediaHeaders, candidate.contentLength)) {
                        val resolved = YtResolvedStream(
                            url = candidate.url,
                            headers = mediaHeaders,
                            codec = candidate.codec,
                            bitrateKbps = candidate.bitrateKbps.takeIf { it > 0 },
                            sampleRateHz = candidate.sampleRateHz,
                            channelCount = candidate.channelCount,
                            mimeType = candidate.mimeType,
                            clientProfile = profile.clientName,
                        )
                        rememberResolvedStream(cacheKey, resolved, nowMs)
                        return@runCatching resolved
                    }
                }
            }

            throw IOException(lastFailureReason ?: "Stream audio YouTube Music tidak tersedia")
        }
    }

    private suspend fun ensureSessionContext(needSts: Boolean): CachedSession {
        val current = cachedSession
        if (current != null && (!needSts || current.signatureTimestamp != null)) {
            return current
        }
        return sessionMutex.withLock {
            val locked = cachedSession
            if (locked != null && (!needSts || locked.signatureTimestamp != null)) {
                return@withLock locked
            }

            val swVisitor = if (locked?.visitorData == null) {
                runCatching { fetchVisitorDataFromSw() }.getOrNull()
            } else {
                locked.visitorData
            }

            val shellInfo = runCatching { fetchMusicShellMetadata() }.getOrNull()
            val version = shellInfo?.clientVersion ?: locked?.webRemixVersion ?: DEFAULT_WEB_REMIX_VERSION
            val visitor = swVisitor ?: shellInfo?.visitorData ?: locked?.visitorData

            val sts = when {
                locked?.signatureTimestamp != null -> locked.signatureTimestamp
                needSts && shellInfo?.jsPath != null -> {
                    runCatching { fetchSignatureTimestamp(shellInfo.jsPath) }.getOrNull()
                }
                else -> null
            }

            CachedSession(
                visitorData = visitor,
                webRemixVersion = version,
                signatureTimestamp = sts,
            ).also { cachedSession = it }
        }
    }

    private data class ShellMetadata(
        val clientVersion: String?,
        val visitorData: String?,
        val jsPath: String?,
    )

    private fun fetchVisitorDataFromSw(): String? {
        val raw = executeGet("https://www.youtube.com/sw.js_data", mapOf("User-Agent" to WEB_USER_AGENT))
        val trimmed = raw.substringAfter("\n", raw.drop(5))
        val parsed = runCatching { json.parseToJsonElement(trimmed) }.getOrNull() ?: return null
        return findVisitorDataRecursive(parsed)
    }

    private fun findVisitorDataRecursive(el: JsonElement): String? = when (el) {
        is JsonArray -> el.firstNotNullOfOrNull(::findVisitorDataRecursive)
        is JsonPrimitive -> el.contentOrNull?.takeIf { VISITOR_DATA_REGEX.matches(it) }
        else -> null
    }

    private fun fetchMusicShellMetadata(): ShellMetadata {
        val (hl, _) = resolveLocale()
        val html = executeGet(
            "$MUSIC_ORIGIN/",
            mapOf(
                "User-Agent" to WEB_USER_AGENT,
                "Accept-Language" to buildAcceptLanguage(hl),
            ),
        )
        return ShellMetadata(
            clientVersion = SHELL_CLIENT_VERSION_REGEX.find(html)?.groupValues?.getOrNull(1),
            visitorData = SHELL_VISITOR_DATA_REGEX.find(html)?.groupValues?.getOrNull(1),
            jsPath = SHELL_JS_URL_REGEX.find(html)?.groupValues?.getOrNull(1),
        )
    }

    private fun fetchSignatureTimestamp(jsPath: String): Int? {
        val fullUrl = when {
            jsPath.startsWith("https://") -> jsPath
            jsPath.isNotEmpty() -> MUSIC_ORIGIN + (if (jsPath.startsWith("/")) "" else "/") + jsPath
            else -> "$MUSIC_ORIGIN/"
        }
        val script = executeGet(
            fullUrl,
            mapOf("User-Agent" to WEB_USER_AGENT),
            readTimeoutMs = 6_000,
            maxBytes = 4 * 1024 * 1024,
        )
        return PLAYER_STS_REGEX.find(script)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private suspend fun postWebRemix(
        endpoint: String,
        session: CachedSession,
        includeGl: Boolean,
        queryParams: Map<String, String> = emptyMap(),
        extras: JsonObjectBuilder.() -> Unit,
    ): JsonObject {
        val (hl, gl) = resolveLocale()
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", session.webRemixVersion)
                    put("hl", hl)
                    if (includeGl) put("gl", gl)
                    session.visitorData?.let { put("visitorData", it) }
                }
                putJsonObject("user") {
                    put("lockedSafetyMode", false)
                }
                putJsonObject("request") {
                    put("useSsl", true)
                }
            }
            extras()
        }
        val headers = buildMap {
            put("User-Agent", WEB_USER_AGENT)
            put("Origin", MUSIC_ORIGIN)
            put("X-Origin", MUSIC_ORIGIN)
            put("Referer", "$MUSIC_ORIGIN/")
            put("X-YouTube-Client-Name", WEB_REMIX_CLIENT_ID)
            put("X-YouTube-Client-Version", session.webRemixVersion)
            put("Accept-Language", buildAcceptLanguage(hl))
            session.visitorData?.let { put("X-Goog-Visitor-Id", it) }
        }
        return postWithRetry("$MUSIC_API_BASE/$endpoint", queryParams + ("hl" to hl), headers, payload)
    }

    private suspend fun callPlayer(
        videoId: String,
        profile: PlayerProfile,
        session: CachedSession,
    ): JsonObject {
        val (hl, gl) = resolveLocale()
        val clientVer = profile.resolveVersion(session.webRemixVersion)
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", profile.clientName)
                    put("clientVersion", clientVer)
                    put("hl", hl)
                    put("gl", gl)
                    session.visitorData?.let { put("visitorData", it) }
                    profile.extraClientFields.forEach { (k, v) -> put(k, v) }
                }
                if (profile.thirdPartyEmbedUrl != null) {
                    putJsonObject("thirdParty") {
                        put("embedUrl", profile.thirdPartyEmbedUrl)
                    }
                }
                putJsonObject("user") {
                    put("lockedSafetyMode", false)
                }
            }
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            if (profile.includeSts && session.signatureTimestamp != null) {
                putJsonObject("playbackContext") {
                    putJsonObject("contentPlaybackContext") {
                        put("html5Preference", "HTML5_PREF_WANTS")
                        put("referer", "$MUSIC_ORIGIN/watch?v=$videoId")
                        put("signatureTimestamp", session.signatureTimestamp)
                    }
                }
            }
        }
        val headers = buildMap {
            put("User-Agent", profile.userAgent)
            put("X-YouTube-Client-Name", profile.clientId)
            put("X-YouTube-Client-Version", clientVer)
            put("Accept-Language", buildAcceptLanguage(hl))
            profile.origin?.let { orig ->
                put("Origin", orig)
                put("X-Origin", orig)
                put("Referer", "$orig/")
            }
            session.visitorData?.let { put("X-Goog-Visitor-Id", it) }
        }
        return postWithRetry("${profile.endpointHost}/youtubei/v1/player", emptyMap(), headers, payload)
    }

    private fun extractCandidates(playerJson: JsonObject): List<AudioCandidate> {
        val streaming = playerJson["streamingData"] as? JsonObject ?: return emptyList()
        val adaptive = (streaming["adaptiveFormats"] as? JsonArray).orEmpty()
        val muxed = (streaming["formats"] as? JsonArray).orEmpty()

        val adaptiveAudio = adaptive.mapNotNull { parseCandidate(it as? JsonObject, allowMuxed = false) }
        if (adaptiveAudio.isNotEmpty()) return adaptiveAudio
        return muxed.mapNotNull { parseCandidate(it as? JsonObject, allowMuxed = true) }
    }

    private fun parseCandidate(obj: JsonObject?, allowMuxed: Boolean): AudioCandidate? {
        if (obj == null) return null
        val directUrl = obj.str("url")
        if (directUrl.isBlank()) return null

        val mimeRaw = obj.str("mimeType")
        val isAudioOnly = mimeRaw.startsWith("audio/", ignoreCase = true)
        if (!allowMuxed && !isAudioOnly) return null

        val itag = obj["itag"]?.jsonPrimitive?.intOrNull ?: 0
        val lowerMime = mimeRaw.lowercase(Locale.US)
        val isOpus = "opus" in lowerMime || itag in OPUS_ITAGS
        val isM4a = "mp4a" in lowerMime || "audio/mp4" in lowerMime || itag in M4A_ITAGS
        val codecLabel = when {
            isOpus -> "OPUS"
            isM4a -> "AAC"
            "vorbis" in lowerMime -> "VORBIS"
            else -> "STREAM"
        }

        val rawBitrate = obj["averageBitrate"]?.jsonPrimitive?.intOrNull
            ?: obj["bitrate"]?.jsonPrimitive?.intOrNull
            ?: 0
        val kbps = (rawBitrate / 1000).coerceAtLeast(0)
        val sampleRate = obj.str("audioSampleRate").toIntOrNull()
            ?: obj["audioSampleRate"]?.jsonPrimitive?.intOrNull
        val channels = obj["audioChannels"]?.jsonPrimitive?.intOrNull
        val contentLength = obj.str("contentLength").toLongOrNull()
            ?: obj["contentLength"]?.jsonPrimitive?.longOrNull

        return AudioCandidate(
            url = directUrl,
            itag = itag,
            mimeType = mimeRaw.substringBefore(';').ifBlank { if (isOpus) "audio/webm" else "audio/mp4" },
            codec = codecLabel,
            isOpus = isOpus,
            isM4a = isM4a,
            bitrateKbps = kbps,
            sampleRateHz = sampleRate,
            channelCount = channels,
            contentLength = contentLength,
        )
    }

    internal fun rankCandidatesForQuality(
        candidates: List<AudioCandidate>,
        quality: StreamAudioQuality,
    ): List<AudioCandidate> {
        val cap = quality.maxKbps
        val withinCap = candidates.filter { it.bitrateKbps == 0 || it.bitrateKbps <= cap }
        val pool = withinCap.ifEmpty {
            listOfNotNull(candidates.minByOrNull { it.bitrateKbps })
        }

        val opusPreferred = pool.filter { it.isOpus }.sortedByDescending { it.bitrateKbps }
        val m4aFallback = pool.filter { it.isM4a }.sortedByDescending { it.bitrateKbps }
        val remaining = pool.filterNot { it in opusPreferred || it in m4aFallback }
            .sortedBy { absDiffFromTarget(it.bitrateKbps, cap) }

        return buildList {
            opusPreferred.firstOrNull()?.let(::add)
            m4aFallback.firstOrNull()?.let(::add)
            addAll(opusPreferred.drop(1))
            addAll(m4aFallback.drop(1))
            addAll(remaining)
        }.distinctBy { it.url }
    }

    private fun absDiffFromTarget(kbps: Int, cap: Int): Int {
        if (cap == Int.MAX_VALUE) return -kbps
        return if (kbps <= cap) cap - kbps else kbps
    }

    private fun probeStreamUrl(
        url: String,
        headers: Map<String, String>,
        contentLength: Long?,
    ): Boolean {
        val startOffset = if (contentLength != null && contentLength > 1_100_000L) 1_048_576L else 0L
        val endOffset = startOffset + 32_767L
        val range = "bytes=$startOffset-$endOffset"
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4_000
                readTimeout = 5_000
                instanceFollowRedirects = true
                setRequestProperty("Range", range)
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299 && code != 206) return@runCatching false
                val type = conn.contentType.orEmpty().lowercase(Locale.US)
                if (type.isNotBlank() && (type.startsWith("text/") || "json" in type || "xml" in type)) {
                    return@runCatching false
                }
                val probeBuf = ByteArray(4096)
                var totalRead = 0
                conn.inputStream.use { stream ->
                    while (totalRead < 16_384) {
                        val read = stream.read(probeBuf)
                        if (read <= 0) break
                        totalRead += read
                    }
                }
                totalRead > 0
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }

    private fun rememberResolvedStream(key: String, stream: YtResolvedStream, nowMs: Long) {
        if (streamCache.size >= MAX_STREAM_CACHE_SIZE) {
            streamCache.entries.removeAll { it.value.expiresAtMs <= nowMs }
            if (streamCache.size >= MAX_STREAM_CACHE_SIZE) {
                val eldest = streamCache.entries.firstOrNull()
                if (eldest != null) streamCache.remove(eldest.key)
            }
        }
        streamCache[key] = CachedStream(stream, nowMs + STREAM_CACHE_TTL_MS)
    }

    private suspend fun postWithRetry(
        baseUrl: String,
        queryParams: Map<String, String>,
        headers: Map<String, String>,
        payload: JsonObject,
    ): JsonObject {
        val allParams = LinkedHashMap<String, String>().apply {
            put("prettyPrint", "false")
            putAll(queryParams)
        }
        val queryString = allParams.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val fullUrl = "$baseUrl?$queryString"
        val bodyBytes = payload.toString().toByteArray(Charsets.UTF_8)

        var lastError: Exception? = null
        var backoffMs = 450L
        repeat(3) { attempt ->
            try {
                return executePostJson(fullUrl, headers, bodyBytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpStatusException) {
                throw e
            } catch (e: IOException) {
                lastError = e
                if (attempt < 2) {
                    delay(backoffMs)
                    backoffMs *= 2
                }
            }
        }
        throw (lastError ?: IOException("Permintaan InnerTube gagal"))
    }

    private fun executePostJson(
        fullUrl: String,
        headers: Map<String, String>,
        bodyBytes: ByteArray,
    ): JsonObject {
        val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8_000
            readTimeout = 14_000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            conn.outputStream.use { it.write(bodyBytes) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw HttpStatusException(code, "YouTube Music HTTP $code")
            }
            json.parseToJsonElement(text).jsonObject
        } finally {
            conn.disconnect()
        }
    }

    private fun executeGet(
        urlString: String,
        headers: Map<String, String>,
        readTimeoutMs: Int = 8_000,
        maxBytes: Int = 2 * 1024 * 1024,
    ): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6_000
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw HttpStatusException(code, "HTTP $code")
            }
            val buf = CharArray(8192)
            val sb = StringBuilder()
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (sb.length < maxBytes) {
                    val read = reader.read(buf)
                    if (read <= 0) break
                    sb.append(buf, 0, read)
                }
            }
            sb.toString()
        } finally {
            conn.disconnect()
        }
    }

    private fun resolveLocale(): Pair<String, String> {
        val locale = Locale.getDefault()
        val lang = locale.language.lowercase(Locale.ROOT).let { code ->
            when (code) {
                "iw" -> "he"
                "in" -> "id"
                "ji" -> "yi"
                else -> code.ifBlank { "en" }
            }
        }
        val country = locale.country.uppercase(Locale.ROOT)
            .takeIf { it.length == 2 && it.all(Char::isLetter) }
            ?: if (lang == "id") "ID" else "US"
        val hl = if (lang == "zh") {
            if (country in setOf("TW", "HK", "MO")) "zh-TW" else "zh-CN"
        } else {
            lang
        }
        return hl to country
    }

    private fun buildAcceptLanguage(hl: String): String =
        if (hl == "en") "en-US,en;q=0.9" else "$hl,en-US;q=0.8,en;q=0.7"

    private fun extractPlayabilityReason(statusObj: JsonObject?): String? {
        if (statusObj == null) return null
        val direct = statusObj.str("reason").takeIf { it.isNotBlank() }
        val subreason = statusObj["errorScreen"]?.let { err ->
            (err as? JsonObject)?.get("playerErrorMessageRenderer")
                ?.let { it as? JsonObject }
                ?.get("subreason")
                ?.let { it as? JsonObject }
                ?.get("runs")
                ?.let { it as? JsonArray }
                ?.joinToString("") { (it as? JsonObject)?.str("text").orEmpty() }
                ?.takeIf { it.isNotBlank() }
        }
        return subreason ?: direct
    }

    private fun JsonObject?.str(key: String): String {
        val el = this?.get(key) ?: return ""
        return runCatching { el.jsonPrimitive.content }.getOrDefault("")
    }

    private class HttpStatusException(val statusCode: Int, message: String) : IOException(message)

    companion object {
        private const val MUSIC_ORIGIN = "https://music.youtube.com"
        private const val MUSIC_API_BASE = "https://music.youtube.com/youtubei/v1"
        private const val WEB_REMIX_CLIENT_ID = "67"
        private const val DEFAULT_WEB_REMIX_VERSION = "1.20261124.13.00"
        private const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"

        private const val STREAM_CACHE_TTL_MS = 20L * 60L * 1000L
        private const val MAX_STREAM_CACHE_SIZE = 48

        private val OPUS_ITAGS = setOf(249, 250, 251, 774)
        private val M4A_ITAGS = setOf(139, 140, 141)

        private val VISITOR_DATA_REGEX: Regex by lazy { Regex("""Cg[A-Za-z0-9_%-]{20,}""") }
        private val SHELL_CLIENT_VERSION_REGEX: Regex by lazy {
            Regex(""""INNERTUBE_CLIENT_VERSION"\s*:\s*"([^"]+)"""")
        }
        private val SHELL_VISITOR_DATA_REGEX: Regex by lazy {
            Regex(""""VISITOR_DATA"\s*:\s*"([^"]+)"""")
        }
        private val SHELL_JS_URL_REGEX: Regex by lazy {
            Regex(""""jsUrl"\s*:\s*"([^"]+)"""")
        }
        private val PLAYER_STS_REGEX: Regex by lazy { Regex("""signatureTimestamp:(\d+)""") }

        private val PLAYER_PROFILES: List<PlayerProfile> by lazy {
            listOf(
                PlayerProfile(
                    id = "WEB_REMIX",
                    clientId = WEB_REMIX_CLIENT_ID,
                    clientName = "WEB_REMIX",
                    clientVersion = null,
                    userAgent = WEB_USER_AGENT,
                    origin = MUSIC_ORIGIN,
                    endpointHost = MUSIC_ORIGIN,
                    includeSts = true,
                ),
                PlayerProfile(
                    id = "ANDROID_VR",
                    clientId = "28",
                    clientName = "ANDROID_VR",
                    clientVersion = "1.65.10",
                    userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 " +
                        "(Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                    origin = null,
                    endpointHost = MUSIC_ORIGIN,
                    extraClientFields = mapOf(
                        "deviceMake" to JsonPrimitive("Oculus"),
                        "deviceModel" to JsonPrimitive("Quest 3"),
                        "osName" to JsonPrimitive("Android"),
                        "osVersion" to JsonPrimitive("12L"),
                    ),
                ),
                PlayerProfile(
                    id = "IOS",
                    clientId = "5",
                    clientName = "IOS",
                    clientVersion = "21.29.1",
                    userAgent = "com.google.ios.youtube/21.29.1 (iPhone16,2; U; CPU iOS 18_5 like Mac OS X;)",
                    origin = null,
                    endpointHost = MUSIC_ORIGIN,
                    extraClientFields = mapOf(
                        "deviceMake" to JsonPrimitive("Apple"),
                        "deviceModel" to JsonPrimitive("iPhone16,2"),
                        "osName" to JsonPrimitive("iOS"),
                        "osVersion" to JsonPrimitive("18.5"),
                    ),
                ),
                PlayerProfile(
                    id = "ANDROID",
                    clientId = "3",
                    clientName = "ANDROID",
                    clientVersion = "21.26.364",
                    userAgent = "com.google.android.youtube/21.26.364 " +
                        "(Linux; U; Android 15; en_US; Pixel 9 Pro; Build/AP4A.250205.002; Cronet/132.0.6834.79) gzip",
                    origin = null,
                    endpointHost = "https://www.youtube.com",
                    extraClientFields = mapOf(
                        "androidSdkVersion" to JsonPrimitive(35),
                        "osName" to JsonPrimitive("Android"),
                        "osVersion" to JsonPrimitive("15"),
                    ),
                ),
                PlayerProfile(
                    id = "TVHTML5_EMBED",
                    clientId = "85",
                    clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                    clientVersion = "2.0",
                    userAgent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version",
                    origin = "https://www.youtube.com",
                    endpointHost = "https://www.youtube.com",
                    thirdPartyEmbedUrl = "https://www.youtube.com",
                ),
            )
        }
    }
}
