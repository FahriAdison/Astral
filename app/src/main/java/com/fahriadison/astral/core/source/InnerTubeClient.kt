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
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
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
        val useApiFormatHeader: Boolean = false,
        val includeQueryIds: Boolean = false,
        val thirdPartyEmbedUrl: String? = null,
        val extraClientFields: Map<String, JsonPrimitive> = emptyMap(),
    ) {
        fun resolveVersion(liveWebRemixVersion: String): String =
            clientVersion ?: liveWebRemixVersion

        fun resolveUserAgent(countryCode: String): String = if (id == "VISIONOS") {
            "com.google.visionos.youtube/${resolveVersion(DEFAULT_WEB_REMIX_VERSION)}" +
                "(RealityDevice17,1; U; CPU visionOS 26_6_0 like Mac OS X; $countryCode)"
        } else {
            userAgent
        }

        // Native device clients reject media requests carrying browser Origin/Referer headers.
        fun mediaHeaders(countryCode: String): Map<String, String> = buildMap {
            put("User-Agent", resolveUserAgent(countryCode))
            put("Accept-Encoding", "identity")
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
        val approxDurationMs: Long = 0L,
    )

    private data class CachedStream(
        val stream: YtResolvedStream,
        val expiresAtMs: Long,
    )

    private data class CachedSession(
        val visitorData: String?,
        val webRemixVersion: String,
        val signatureTimestamp: Int?,
        val jsPath: String?,
        val playerJsScript: String?,
        val fetchedAtMs: Long,
    )

    private val json: Json by lazy { Json { ignoreUnknownKeys = true } }
    private val sessionMutex = Mutex()
    private val streamCache = ConcurrentHashMap<String, CachedStream>()
    private val streamCacheEvictionLock = Any()
    private val clientVisitorIds = ConcurrentHashMap<String, String>()
    private val random = SecureRandom()

    @Volatile
    private var cachedSession: CachedSession? = null

    fun getCachedAudioStream(
        videoId: String,
        quality: StreamAudioQuality,
    ): YtResolvedStream? {
        val cacheKey = "$videoId:${quality.name}"
        val nowMs = System.currentTimeMillis()
        val cached = streamCache[cacheKey] ?: return null
        if (cached.expiresAtMs <= nowMs) {
            streamCache.remove(cacheKey, cached)
            return null
        }
        return cached.stream
    }

    fun seedCachedStream(
        videoId: String,
        quality: StreamAudioQuality,
        stream: YtResolvedStream,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val effectiveExpiresAt = if (stream.expiresAtMs > 0L) {
            stream.expiresAtMs
        } else {
            computeExpiresAtMs(stream.url, nowMs)
        }
        if (effectiveExpiresAt <= nowMs) return false
        val key = "$videoId:${quality.name}"
        streamCache[key] = CachedStream(stream.copy(expiresAtMs = effectiveExpiresAt), effectiveExpiresAt)
        return true
    }

    fun evictVideoStream(videoId: String) {
        if (videoId.isBlank()) return
        val prefix = "$videoId:"
        streamCache.keys.removeAll { it.startsWith(prefix) }
    }

    fun invalidateSession() {
        cachedSession = null
        clientVisitorIds.clear()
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

    suspend fun getSearchSuggestions(input: String): JsonObject = withContext(Dispatchers.IO) {
        val session = ensureSessionContext(needSts = false)
        postWebRemix("music/get_search_suggestions", session, includeGl = true) {
            put("input", input)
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
        excludedProfiles: Set<String> = emptySet(),
        forceRefresh: Boolean = false,
    ): Result<YtResolvedStream> = withContext(Dispatchers.IO) {
        runCatching {
            val cacheKey = "$videoId:${quality.name}"
            val nowMs = System.currentTimeMillis()
            if (forceRefresh) {
                evictVideoStream(videoId)
            } else {
                streamCache[cacheKey]?.takeIf { it.expiresAtMs > nowMs }?.let { cached ->
                    if (cached.stream.clientProfile !in excludedProfiles) {
                        return@runCatching cached.stream
                    }
                }
            }

            if (forceRefresh) {
                invalidateSession()
            }

            var webSession: CachedSession? = null
            val nativeBaseSession = CachedSession(
                visitorData = null,
                webRemixVersion = DEFAULT_WEB_REMIX_VERSION,
                signatureTimestamp = null,
                jsPath = null,
                playerJsScript = null,
                fetchedAtMs = nowMs,
            )
            var lastFailureReason: String? = null

            val candidateProfiles = PLAYER_PROFILES.filterNot { it.clientName in excludedProfiles }
            if (candidateProfiles.isEmpty()) {
                throw IOException("Semua profil klien YouTube Music telah dicoba")
            }

            for (profile in candidateProfiles) {
                val activeSession = if (profile.includeSts || profile.origin != null) {
                    webSession ?: ensureSessionContext(
                        needSts = profile.includeSts,
                        forceRefresh = forceRefresh,
                    ).also { webSession = it }
                } else {
                    nativeBaseSession
                }
                val cpn = generateRandomToken(16)
                val playerJson = try {
                    callPlayer(videoId, profile, activeSession, cpn)
                } catch (err: CancellationException) {
                    throw err
                } catch (err: Exception) {
                    lastFailureReason = err.message
                    continue
                }

                val videoDetailsObj = playerJson["videoDetails"] as? JsonObject
                val returnedVideoId = videoDetailsObj?.str("videoId")
                if (returnedVideoId != null && returnedVideoId.isNotBlank() && returnedVideoId != videoId) {
                    lastFailureReason = "Client ${profile.clientName} tidak mengembalikan video yang diminta"
                    continue
                }
                val videoDurationMs = videoDetailsObj?.str("lengthSeconds")
                    ?.toLongOrNull()
                    ?.takeIf { it > 0L }
                    ?.times(1_000L)
                    ?: 0L

                val statusObj = playerJson["playabilityStatus"] as? JsonObject
                val status = statusObj.str("status")
                val reason = extractPlayabilityReason(statusObj)
                if (!status.equals("OK", ignoreCase = true) && !reason.isNullOrBlank()) {
                    lastFailureReason = reason
                }

                val poToken = ((playerJson["serviceIntegrityDimensions"] as? JsonObject)?.str("poToken"))
                    ?.takeIf { it.isNotBlank() }

                val candidates = extractCandidates(
                    playerJson = playerJson,
                    playerJsScript = activeSession.playerJsScript,
                    cpn = cpn,
                    poToken = poToken,
                )
                if (candidates.isEmpty()) {
                    continue
                }

                val ranked = rankCandidatesForQuality(candidates, quality)
                val (_, countryCode) = resolveLocale()
                val mediaHeaders = profile.mediaHeaders(countryCode)

                for (candidate in ranked.take(2)) {
                    if (probeStreamUrl(candidate.url, mediaHeaders)) {
                        val expiresAtMs = computeExpiresAtMs(candidate.url, nowMs)
                        val resolved = YtResolvedStream(
                            url = candidate.url,
                            headers = mediaHeaders,
                            codec = candidate.codec,
                            bitrateKbps = candidate.bitrateKbps.takeIf { it > 0 },
                            sampleRateHz = candidate.sampleRateHz,
                            channelCount = candidate.channelCount,
                            mimeType = candidate.mimeType,
                            clientProfile = profile.clientName,
                            durationMs = videoDurationMs.takeIf { it > 0L } ?: candidate.approxDurationMs,
                            expiresAtMs = expiresAtMs,
                        )
                        rememberResolvedStream(cacheKey, resolved, nowMs, expiresAtMs)
                        return@runCatching resolved
                    }
                }
            }

            throw IOException(lastFailureReason ?: "Stream audio YouTube Music tidak tersedia")
        }
    }

    private suspend fun ensureSessionContext(
        needSts: Boolean,
        forceRefresh: Boolean = false,
    ): CachedSession {
        val nowMs = System.currentTimeMillis()
        val current = cachedSession
        val isFresh = current != null &&
            !forceRefresh &&
            (nowMs - current.fetchedAtMs) < SESSION_TTL_MS &&
            (!needSts || (current.signatureTimestamp != null && !current.playerJsScript.isNullOrBlank()))
        if (isFresh && current != null) {
            return current
        }
        return sessionMutex.withLock {
            val lockNowMs = System.currentTimeMillis()
            val locked = cachedSession
            val lockedFresh = locked != null &&
                !forceRefresh &&
                (lockNowMs - locked.fetchedAtMs) < SESSION_TTL_MS &&
                (!needSts || (locked.signatureTimestamp != null && !locked.playerJsScript.isNullOrBlank()))
            if (lockedFresh && locked != null) {
                return@withLock locked
            }

            val swVisitor = if (forceRefresh || locked?.visitorData == null) {
                runCatching { fetchVisitorDataFromSw() }.getOrNull()
            } else {
                locked.visitorData
            }

            val shellInfo = runCatching { fetchMusicShellMetadata() }.getOrNull()
            val version = shellInfo?.clientVersion ?: locked?.webRemixVersion ?: DEFAULT_WEB_REMIX_VERSION
            val visitor = swVisitor ?: shellInfo?.visitorData ?: locked?.visitorData
            val jsPath = shellInfo?.jsPath ?: locked?.jsPath ?: runCatching { fetchIframePlayerJsUrl() }.getOrNull()

            var sts = if (forceRefresh) null else locked?.signatureTimestamp
            var playerScript = if (forceRefresh) null else locked?.playerJsScript
            if (needSts && (sts == null || playerScript.isNullOrBlank()) && !jsPath.isNullOrBlank()) {
                val fetchedScript = runCatching { fetchPlayerJsScript(jsPath) }.getOrNull()
                if (!fetchedScript.isNullOrBlank()) {
                    playerScript = fetchedScript
                    sts = PLAYER_STS_REGEX.find(fetchedScript)?.groupValues?.getOrNull(1)?.toIntOrNull()
                }
            }

            CachedSession(
                visitorData = visitor,
                webRemixVersion = version,
                signatureTimestamp = sts,
                jsPath = jsPath,
                playerJsScript = playerScript,
                fetchedAtMs = lockNowMs,
            ).also { cachedSession = it }
        }
    }

    private data class ShellMetadata(
        val clientVersion: String?,
        val visitorData: String?,
        val jsPath: String?,
    )

    private fun fetchVisitorDataFromSw(): String? {
        val raw = executeGet(
            "https://www.youtube.com/sw.js_data",
            mapOf(
                "User-Agent" to WEB_USER_AGENT,
                "Origin" to "https://www.youtube.com",
                "Referer" to "https://www.youtube.com/",
            ),
        )
        val trimmed = raw.substringAfter("\n", raw.drop(5))
        val parsed = runCatching { json.parseToJsonElement(trimmed) }.getOrNull() ?: return null
        return findVisitorDataRecursive(parsed)
    }

    private fun fetchClientVisitorId(profile: PlayerProfile, clientVersion: String): String? {
        clientVisitorIds[profile.clientName]?.let { return it }
        val (hl, gl) = resolveLocale()
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", profile.clientName)
                    put("clientVersion", clientVersion)
                    put("hl", hl)
                    put("gl", gl)
                    profile.extraClientFields.forEach { (k, v) -> put(k, v) }
                }
            }
        }
        val headers = buildMap {
            put("User-Agent", profile.resolveUserAgent(gl))
            if (profile.useApiFormatHeader) {
                put("X-Goog-Api-Format-Version", "2")
            }
        }
        val resp = runCatching {
            executePostJson(
                "${profile.endpointHost}/youtubei/v1/visitor_id?prettyPrint=false",
                headers,
                payload.toString().toByteArray(Charsets.UTF_8),
            )
        }.getOrNull() ?: return null
        val visitor = (resp["responseContext"] as? JsonObject)?.str("visitorData")
            ?.takeIf { it.isNotBlank() }
        if (visitor != null) {
            clientVisitorIds[profile.clientName] = visitor
        }
        return visitor
    }

    private fun fetchIframePlayerJsUrl(): String? {
        val raw = runCatching {
            executeGet("https://www.youtube.com/iframe_api", mapOf("User-Agent" to WEB_USER_AGENT))
        }.getOrNull() ?: return null
        val hash = IFRAME_PLAYER_HASH_REGEX.find(raw)?.groupValues?.getOrNull(1) ?: return null
        return "https://www.youtube.com/s/player/$hash/player_ias.vflset/en_US/base.js"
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

    private fun fetchPlayerJsScript(jsPath: String): String? {
        val fullUrl = when {
            jsPath.startsWith("https://", ignoreCase = true) -> jsPath
            jsPath.startsWith("//") -> "https:$jsPath"
            jsPath.startsWith("/") -> "$MUSIC_ORIGIN$jsPath"
            jsPath.isNotEmpty() -> "$MUSIC_ORIGIN/$jsPath"
            else -> return null
        }
        if (!fullUrl.startsWith("https://", ignoreCase = true)) return null
        return executeGet(
            fullUrl,
            mapOf("User-Agent" to WEB_USER_AGENT),
            readTimeoutMs = 6_000,
            maxBytes = 4 * 1024 * 1024,
        )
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
        cpn: String,
    ): JsonObject {
        val (hl, gl) = resolveLocale()
        val clientVer = profile.resolveVersion(session.webRemixVersion)
        val userAgent = profile.resolveUserAgent(gl)
        val profileVisitor = if (profile.origin != null) {
            session.visitorData
        } else {
            fetchClientVisitorId(profile, clientVer)
        }
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", profile.clientName)
                    put("clientVersion", clientVer)
                    put("hl", hl)
                    put("gl", gl)
                    profileVisitor?.let { put("visitorData", it) }
                    profile.extraClientFields.forEach { (k, v) -> put(k, v) }
                }
                if (profile.thirdPartyEmbedUrl != null) {
                    putJsonObject("thirdParty") {
                        put("embedUrl", profile.thirdPartyEmbedUrl)
                    }
                }
                putJsonObject("request") {
                    put("useSsl", true)
                }
                putJsonObject("user") {
                    put("lockedSafetyMode", false)
                }
            }
            put("videoId", videoId)
            put("cpn", cpn)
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
            put("User-Agent", userAgent)
            put("Accept-Language", buildAcceptLanguage(hl))
            if (profile.useApiFormatHeader) {
                put("X-Goog-Api-Format-Version", "2")
            } else {
                put("X-YouTube-Client-Name", profile.clientId)
                put("X-YouTube-Client-Version", clientVer)
            }
            profile.origin?.let { orig ->
                put("Origin", orig)
                put("X-Origin", orig)
                put("Referer", "$orig/")
            }
            profileVisitor?.let { put("X-Goog-Visitor-Id", it) }
        }
        val query = if (profile.includeQueryIds) {
            mapOf("t" to generateRandomToken(12), "id" to videoId)
        } else {
            emptyMap()
        }
        return postWithRetry("${profile.endpointHost}/youtubei/v1/player", query, headers, payload)
    }

    private fun extractCandidates(
        playerJson: JsonObject,
        playerJsScript: String?,
        cpn: String,
        poToken: String?,
    ): List<AudioCandidate> {
        val streaming = playerJson["streamingData"] as? JsonObject ?: return emptyList()
        val adaptive = (streaming["adaptiveFormats"] as? JsonArray).orEmpty()
        val muxed = (streaming["formats"] as? JsonArray).orEmpty()

        val adaptiveAudio = adaptive.mapNotNull {
            parseCandidate(it as? JsonObject, allowMuxed = false, playerJsScript = playerJsScript, cpn = cpn, poToken = poToken)
        }
        if (adaptiveAudio.isNotEmpty()) return adaptiveAudio
        return muxed.mapNotNull {
            parseCandidate(it as? JsonObject, allowMuxed = true, playerJsScript = playerJsScript, cpn = cpn, poToken = poToken)
        }
    }

    private fun parseCandidate(
        obj: JsonObject?,
        allowMuxed: Boolean,
        playerJsScript: String?,
        cpn: String,
        poToken: String?,
    ): AudioCandidate? {
        if (obj == null) return null
        val mimeRaw = obj.str("mimeType")
        val isAudioOnly = mimeRaw.startsWith("audio/", ignoreCase = true)
        if (!allowMuxed && !isAudioOnly) return null

        val rawDirectUrl = obj.str("url")
        var resolvedUrl = if (rawDirectUrl.isNotBlank()) {
            rawDirectUrl
        } else {
            val cipherRaw = obj.str("signatureCipher").ifBlank { obj.str("cipher") }
            if (cipherRaw.isBlank()) return null
            resolveCipherUrl(cipherRaw, playerJsScript) ?: return null
        }

        if (!resolvedUrl.startsWith("https://", ignoreCase = true)) return null
        resolvedUrl = appendMissingQueryParam(resolvedUrl, "cpn", cpn)
        if (!poToken.isNullOrBlank()) {
            resolvedUrl = appendMissingQueryParam(resolvedUrl, "pot", URLEncoder.encode(poToken, "UTF-8"))
        }

        val itag = obj.intOrNull("itag") ?: 0
        val lowerMime = mimeRaw.lowercase(Locale.US)
        val isOpus = "opus" in lowerMime || itag in OPUS_ITAGS
        val isM4a = "mp4a" in lowerMime || "audio/mp4" in lowerMime || itag in M4A_ITAGS
        val codecLabel = when {
            isOpus -> "OPUS"
            isM4a -> "AAC"
            "vorbis" in lowerMime -> "VORBIS"
            else -> "STREAM"
        }

        val rawBitrate = obj.intOrNull("averageBitrate")
            ?: obj.intOrNull("bitrate")
            ?: 0
        val kbps = (rawBitrate / 1000).coerceAtLeast(0)
        val sampleRate = obj.intOrNull("audioSampleRate")
        val channels = obj.intOrNull("audioChannels")
        val contentLength = obj.longOrNull("contentLength")
        val approxDurationMs = obj.longOrNull("approxDurationMs") ?: 0L

        return AudioCandidate(
            url = resolvedUrl,
            itag = itag,
            mimeType = mimeRaw.substringBefore(';').ifBlank { if (isOpus) "audio/webm" else "audio/mp4" },
            codec = codecLabel,
            isOpus = isOpus,
            isM4a = isM4a,
            bitrateKbps = kbps,
            sampleRateHz = sampleRate,
            channelCount = channels,
            contentLength = contentLength,
            approxDurationMs = approxDurationMs.coerceAtLeast(0L),
        )
    }

    private fun resolveCipherUrl(cipherRaw: String, playerJsScript: String?): String? {
        val params = parseFormEncodedMap(cipherRaw)
        val baseUrl = params["url"] ?: return null
        val encSig = params["s"] ?: return baseUrl
        val sigParamName = params["sp"]?.takeIf { it.isNotBlank() } ?: "signature"
        val script = playerJsScript?.takeIf { it.isNotBlank() } ?: return null
        val decodedSig = deobfuscateSignature(encSig, script) ?: return null
        val encodedSig = URLEncoder.encode(decodedSig, "UTF-8")
        return appendOrReplaceQueryParam(baseUrl, sigParamName, encodedSig)
    }

    private fun parseFormEncodedMap(raw: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (pair in raw.split('&')) {
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) continue
            val k = runCatching { URLDecoder.decode(pair.substring(0, eqIdx), "UTF-8") }.getOrNull() ?: continue
            val v = runCatching { URLDecoder.decode(pair.substring(eqIdx + 1), "UTF-8") }.getOrNull() ?: ""
            out[k] = v
        }
        return out
    }

    private fun appendMissingQueryParam(url: String, key: String, encodedOrSafeValue: String): String {
        val marker1 = "?$key="
        val marker2 = "&$key="
        if (url.contains(marker1) || url.contains(marker2)) return url
        val sep = if ('?' in url) '&' else '?'
        return "$url$sep$key=$encodedOrSafeValue"
    }

    private fun appendOrReplaceQueryParam(url: String, key: String, value: String): String {
        val regex = Regex("""([?&])${Regex.escape(key)}=[^&]*""")
        return if (regex.containsMatchIn(url)) {
            regex.replace(url) { "${it.groupValues[1]}$key=$value" }
        } else {
            val sep = if ('?' in url) '&' else '?'
            "$url$sep$key=$value"
        }
    }

    /**
     * Evaluates basic JS signature swap/reverse/splice helper steps found in player scripts.
     */
    private fun deobfuscateSignature(obfuscatedSig: String, script: String): String? {
        val fnName = SIG_FN_PATTERNS.firstNotNullOfOrNull { pat ->
            pat.find(script)?.groupValues?.getOrNull(1)
        } ?: return null

        val body = extractFunctionBody(script, fnName) ?: return null
        val helperName = Regex("""([A-Za-z0-9_$]{2,})\.[A-Za-z0-9_$]{2,}\(""").find(body)?.groupValues?.getOrNull(1)
            ?: return null
        val helperBlock = extractObjectLiteral(script, helperName) ?: return null
        val helperOps = parseHelperOperations(helperBlock)
        if (helperOps.isEmpty()) return null

        val chars = obfuscatedSig.toCharArray().toMutableList()
        val callPattern = Regex("""${Regex.escape(helperName)}\.([A-Za-z0-9_$]+)\([^,)]*,\s*(\d+)\)""")
        var matchedStep = false
        for (match in callPattern.findAll(body)) {
            val method = match.groupValues[1]
            val arg = match.groupValues[2].toIntOrNull() ?: continue
            val op = helperOps[method] ?: continue
            matchedStep = true
            when (op) {
                SigTransformOp.REVERSE -> chars.reverse()
                SigTransformOp.SPLICE -> {
                    val count = arg.coerceIn(0, chars.size)
                    repeat(count) { if (chars.isNotEmpty()) chars.removeAt(0) }
                }
                SigTransformOp.SWAP -> {
                    if (chars.isNotEmpty()) {
                        val idx = arg % chars.size
                        val tmp = chars[0]
                        chars[0] = chars[idx]
                        chars[idx] = tmp
                    }
                }
            }
        }
        return if (matchedStep) chars.joinToString("") else null
    }

    private enum class SigTransformOp { REVERSE, SPLICE, SWAP }

    private fun extractFunctionBody(script: String, fnName: String): String? {
        val escaped = Regex.escape(fnName)
        val anchor = Regex("""(?:var\s+|[,;\n]\s*)?$escaped\s*=\s*function\([^)]*\)\s*\{""")
        val m = anchor.find(script) ?: return null
        val start = m.range.last + 1
        var depth = 1
        var i = start
        while (i < script.length && depth > 0) {
            when (script[i]) {
                '{' -> depth++
                '}' -> depth--
            }
            i++
        }
        return if (depth == 0) script.substring(start, i - 1) else null
    }

    private fun extractObjectLiteral(script: String, objName: String): String? {
        val escaped = Regex.escape(objName)
        val anchor = Regex("""(?:var\s+|let\s+|const\s+)$escaped\s*=\s*\{""")
        val m = anchor.find(script) ?: return null
        val start = m.range.last + 1
        var depth = 1
        var i = start
        while (i < script.length && depth > 0) {
            when (script[i]) {
                '{' -> depth++
                '}' -> depth--
            }
            i++
        }
        return if (depth == 0) script.substring(start, i - 1) else null
    }

    private fun parseHelperOperations(helperBlock: String): Map<String, SigTransformOp> {
        val ops = HashMap<String, SigTransformOp>()
        val entryPattern = Regex("""([A-Za-z0-9_$]+)\s*:\s*function\([^)]*\)\s*\{([^}]*)\}""")
        for (match in entryPattern.findAll(helperBlock)) {
            val name = match.groupValues[1]
            val body = match.groupValues[2]
            val op = when {
                ".reverse(" in body -> SigTransformOp.REVERSE
                ".splice(" in body -> SigTransformOp.SPLICE
                "%" in body && "length" in body -> SigTransformOp.SWAP
                else -> null
            }
            if (op != null) ops[name] = op
        }
        return ops
    }

    private fun generateRandomToken(length: Int): String {
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(NONCE_ALPHABET[random.nextInt(NONCE_ALPHABET.length)])
        }
        return sb.toString()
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
    ): Boolean {
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 1_800
                readTimeout = 2_000
                instanceFollowRedirects = true
                setRequestProperty("Range", "bytes=0-65535")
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

    internal fun computeExpiresAtMs(url: String, nowMs: Long = System.currentTimeMillis()): Long {
        val expireParamSec = STREAM_EXPIRE_REGEX.find(url)?.groupValues?.getOrNull(1)?.toLongOrNull()
        return if (expireParamSec != null && expireParamSec > 0L) {
            val urlExpireMs = (expireParamSec * 1000L) - STREAM_EXPIRY_SAFETY_MARGIN_MS
            urlExpireMs.coerceIn(nowMs + MIN_STREAM_CACHE_TTL_MS, nowMs + STREAM_CACHE_TTL_MS)
        } else {
            nowMs + STREAM_CACHE_TTL_MS
        }
    }

    internal fun rememberResolvedStream(
        key: String,
        stream: YtResolvedStream,
        nowMs: Long = System.currentTimeMillis(),
        expiresAtMs: Long = computeExpiresAtMs(stream.url, nowMs),
    ) {
        if (streamCache.size >= MAX_STREAM_CACHE_SIZE) {
            synchronized(streamCacheEvictionLock) {
                if (streamCache.size >= MAX_STREAM_CACHE_SIZE) {
                    streamCache.entries.removeAll { it.value.expiresAtMs <= nowMs }
                    if (streamCache.size >= MAX_STREAM_CACHE_SIZE) {
                        val earliestKey = streamCache.entries.minByOrNull { it.value.expiresAtMs }?.key
                        if (earliestKey != null) streamCache.remove(earliestKey)
                    }
                }
            }
        }
        streamCache[key] = CachedStream(stream.copy(expiresAtMs = expiresAtMs), expiresAtMs)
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
            parseJsonObjectOrThrow(text)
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

    internal fun parseJsonObjectOrThrow(raw: String): JsonObject {
        val parsed = try {
            json.parseToJsonElement(raw)
        } catch (e: Exception) {
            throw IOException("Respons InnerTube bukan JSON valid", e)
        }
        return (parsed as? JsonObject)
            ?: throw IOException("Respons InnerTube bukan JSON object")
    }

    internal fun parseAudioCandidateForTest(obj: JsonObject): AudioCandidate? =
        parseAudioCandidate(
            obj = obj,
            allowMuxed = false,
            playerJsScript = null,
            cpn = "testcpn",
            poToken = null,
        )

    private fun JsonObject?.str(key: String): String {
        val el = this?.get(key) ?: return ""
        return runCatching { el.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject?.intOrNull(key: String): Int? {
        val prim = (this?.get(key) as? JsonPrimitive) ?: return null
        return prim.intOrNull ?: prim.contentOrNull?.toIntOrNull()
    }

    private fun JsonObject?.longOrNull(key: String): Long? {
        val prim = (this?.get(key) as? JsonPrimitive) ?: return null
        return prim.longOrNull ?: prim.contentOrNull?.toLongOrNull()
    }

    private class HttpStatusException(val statusCode: Int, message: String) : IOException(message)

    companion object {
        private const val MUSIC_ORIGIN = "https://music.youtube.com"
        private const val MUSIC_API_BASE = "https://music.youtube.com/youtubei/v1"
        private const val GOOGLEAPIS_HOST = "https://youtubei.googleapis.com"
        private const val WEB_REMIX_CLIENT_ID = "67"
        private const val DEFAULT_WEB_REMIX_VERSION = "1.20261124.13.00"
        private const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"

        private const val SESSION_TTL_MS = 15L * 60L * 1000L
        private const val STREAM_CACHE_TTL_MS = 18L * 60L * 1000L
        private const val MIN_STREAM_CACHE_TTL_MS = 45_000L
        private const val STREAM_EXPIRY_SAFETY_MARGIN_MS = 90_000L
        internal const val MAX_STREAM_CACHE_SIZE = 48
        private const val NONCE_ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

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
        private val PLAYER_STS_REGEX: Regex by lazy { Regex("""signatureTimestamp[=:](\d+)""") }
        private val IFRAME_PLAYER_HASH_REGEX: Regex by lazy { Regex("""player\\/([a-z0-9]{8})\\/""") }
        private val STREAM_EXPIRE_REGEX: Regex by lazy { Regex("""[?&]expire=(\d+)""") }

        private val SIG_FN_PATTERNS: List<Regex> by lazy {
            listOf(
                Regex("""\bm=([a-zA-Z0-9$]{2,})\(decodeURIComponent\(h\.s\)\)"""),
                Regex("""\bc&&\(c=([a-zA-Z0-9$]{2,})\(decodeURIComponent\(c\)\)"""),
                Regex("""(?:\b|[^a-zA-Z0-9$])([a-zA-Z0-9$]{2,})\s*=\s*function\(\s*a\s*\)\s*\{\s*a\s*=\s*a\.split\(\s*""\s*\)"""),
            )
        }

        private val PLAYER_PROFILES: List<PlayerProfile> by lazy {
            listOf(
                PlayerProfile(
                    id = "VISIONOS",
                    clientId = "101",
                    clientName = "VISIONOS",
                    clientVersion = "1.04",
                    userAgent = "com.google.visionos.youtube/1.04" +
                        "(RealityDevice17,1; U; CPU visionOS 26_6_0 like Mac OS X; US)",
                    origin = null,
                    endpointHost = GOOGLEAPIS_HOST,
                    useApiFormatHeader = true,
                    includeQueryIds = true,
                    extraClientFields = mapOf(
                        "clientScreen" to JsonPrimitive("WATCH"),
                        "platform" to JsonPrimitive("MOBILE"),
                        "deviceMake" to JsonPrimitive("Apple"),
                        "deviceModel" to JsonPrimitive("RealityDevice17,1"),
                        "osName" to JsonPrimitive("visionOS"),
                        "osVersion" to JsonPrimitive("26.6.0.23O770"),
                    ),
                ),
                PlayerProfile(
                    id = "ANDROID_VR",
                    clientId = "28",
                    clientName = "ANDROID_VR",
                    clientVersion = "1.65.10",
                    userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 " +
                        "(Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                    origin = null,
                    endpointHost = GOOGLEAPIS_HOST,
                    useApiFormatHeader = true,
                    extraClientFields = mapOf(
                        "platform" to JsonPrimitive("MOBILE"),
                        "deviceMake" to JsonPrimitive("Oculus"),
                        "deviceModel" to JsonPrimitive("Quest 3"),
                        "osName" to JsonPrimitive("Android"),
                        "osVersion" to JsonPrimitive("12L"),
                    ),
                ),
                PlayerProfile(
                    id = "ANDROID_MUSIC",
                    clientId = "21",
                    clientName = "ANDROID_MUSIC",
                    clientVersion = "7.29.52",
                    userAgent = "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 14) gzip",
                    origin = null,
                    endpointHost = GOOGLEAPIS_HOST,
                    useApiFormatHeader = true,
                    extraClientFields = mapOf(
                        "platform" to JsonPrimitive("MOBILE"),
                        "osName" to JsonPrimitive("Android"),
                        "osVersion" to JsonPrimitive("14"),
                        "androidSdkVersion" to JsonPrimitive(34),
                    ),
                ),
                PlayerProfile(
                    id = "IOS",
                    clientId = "5",
                    clientName = "IOS",
                    clientVersion = "21.29.1",
                    userAgent = "com.google.ios.youtube/21.29.1 (iPhone16,2; U; CPU iOS 18_5 like Mac OS X;)",
                    origin = null,
                    endpointHost = GOOGLEAPIS_HOST,
                    useApiFormatHeader = true,
                    extraClientFields = mapOf(
                        "platform" to JsonPrimitive("MOBILE"),
                        "deviceMake" to JsonPrimitive("Apple"),
                        "deviceModel" to JsonPrimitive("iPhone16,2"),
                        "osName" to JsonPrimitive("iOS"),
                        "osVersion" to JsonPrimitive("18.5"),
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
                    includeSts = true,
                    thirdPartyEmbedUrl = "https://www.youtube.com",
                ),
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
            )
        }
    }
}
