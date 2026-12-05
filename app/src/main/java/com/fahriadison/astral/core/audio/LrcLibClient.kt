package com.fahriadison.astral.core.audio

import android.content.Context
import com.fahriadison.astral.core.model.LyricsResult
import com.fahriadison.astral.core.model.LyricsSource
import com.fahriadison.astral.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs

class LrcLibClient(
    context: Context,
) {
    private val cacheDir = File(context.applicationContext.cacheDir, "lyrics_cache")
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchLyrics(track: Track): LyricsResult = withContext(Dispatchers.IO) {
        val cleanTitle = cleanTitle(track.title)
        val cleanArtist = cleanArtist(track.artist)
        if (cleanTitle.isBlank()) return@withContext LyricsResult()

        val durationSec = ((track.durationMs + 500L) / 1000L).toInt().takeIf { it > 0 }
        val cacheKey = buildCacheKey(cleanTitle, cleanArtist, durationSec)

        readFromCache(cacheKey, track.durationMs)?.let { return@withContext it }

        val exactHit = queryGetEndpoint(
            title = cleanTitle,
            artist = cleanArtist,
            album = cleanAlbum(track.album),
            durationSec = durationSec,
        )
        val exactWithinTightTolerance = exactHit != null &&
            exactHit.syncedLyrics.isNotBlank() &&
            (durationSec == null || exactHit.durationSec == null ||
                abs(exactHit.durationSec - durationSec) <= TIGHT_DURATION_TOLERANCE_SEC)
        val resolved = if (exactWithinTightTolerance) {
            exactHit
        } else {
            val searchHit = querySearchEndpoint(
                title = cleanTitle,
                artist = cleanArtist,
                durationSec = durationSec,
            )
            val pool = listOfNotNull(exactHit, searchHit)
            selectBestCandidate(pool, cleanTitle, cleanArtist, durationSec)
                ?: pool.maxByOrNull {
                    tokenOverlap(
                        tokenize(cleanTitle) + tokenize(cleanArtist),
                        tokenize(it.trackName) + tokenize(it.artistName),
                    )
                }
                ?: exactHit
                ?: searchHit
        }

        if (resolved == null) {
            writeNegativeCache(cacheKey)
            return@withContext LyricsResult()
        }

        if (resolved.syncedLyrics.isNotBlank()) {
            val parsedSynced = LrcParser.parseScaled(
                rawContent = resolved.syncedLyrics,
                trackDurationMs = track.durationMs,
                lyricDurationSec = resolved.durationSec,
            )
            if (LrcParser.isSynced(parsedSynced)) {
                writeTextCache(File(cacheDir, "$cacheKey.lrc"), resolved.syncedLyrics)
                resolved.durationSec?.takeIf { it > 0 }?.let { durSec ->
                    writeTextCache(File(cacheDir, "$cacheKey.dur"), durSec.toString())
                }
                return@withContext LyricsResult(
                    lines = parsedSynced,
                    source = LyricsSource.LRCLIB_SYNCED,
                    isSynced = true,
                )
            }
        }

        if (resolved.plainLyrics.isNotBlank()) {
            val parsedPlain = LrcParser.parseUnsynced(resolved.plainLyrics)
            if (parsedPlain.isNotEmpty()) {
                writeTextCache(File(cacheDir, "$cacheKey.txt"), resolved.plainLyrics)
                return@withContext LyricsResult(
                    lines = parsedPlain,
                    source = LyricsSource.LRCLIB_PLAIN,
                    isSynced = false,
                )
            }
        }

        writeNegativeCache(cacheKey)
        LyricsResult()
    }

    internal data class LrcLibHit(
        val trackName: String,
        val artistName: String,
        val durationSec: Int?,
        val syncedLyrics: String,
        val plainLyrics: String,
        val instrumental: Boolean,
    )

    private fun queryGetEndpoint(
        title: String,
        artist: String,
        album: String,
        durationSec: Int?,
    ): LrcLibHit? {
        if (artist.isBlank()) return null
        val params = LinkedHashMap<String, String>().apply {
            put("track_name", title)
            put("artist_name", artist)
            if (album.isNotBlank()) put("album_name", album)
            if (durationSec != null && durationSec in 1..3600) {
                put("duration", durationSec.toString())
            }
        }
        val url = "$BASE_URL/get?${encodeQuery(params)}"
        val raw = executeGetOrNull(url) ?: return null
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        return parseHit(obj)
    }

    private fun querySearchEndpoint(
        title: String,
        artist: String,
        durationSec: Int?,
    ): LrcLibHit? {
        val params = LinkedHashMap<String, String>().apply {
            if (artist.isNotBlank()) {
                put("track_name", title)
                put("artist_name", artist)
            } else {
                put("q", title)
            }
        }
        val url = "$BASE_URL/search?${encodeQuery(params)}"
        val raw = executeGetOrNull(url) ?: return null
        val array = runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return null
        if (array.isEmpty()) return null

        val candidates = array.mapNotNull { el ->
            (el as? JsonObject)?.let(::parseHit)
        }
        return selectBestCandidate(candidates, title, artist, durationSec)
    }

    private fun parseHit(obj: JsonObject): LrcLibHit? {
        val track = obj.str("trackName").ifBlank { obj.str("name") }
        if (track.isBlank()) return null
        val artist = obj.str("artistName")
        val dur = obj["duration"]?.jsonPrimitive?.doubleOrNull?.toInt()
        val synced = obj.str("syncedLyrics")
        val plain = obj.str("plainLyrics")
        val instrumental = obj["instrumental"]?.jsonPrimitive?.booleanOrNull ?: false
        if (instrumental && synced.isBlank() && plain.isBlank()) {
            return LrcLibHit(track, artist, dur, "", "", true)
        }
        return LrcLibHit(track, artist, dur, synced, plain, instrumental)
    }

    private fun executeGetOrNull(urlString: String): String? {
        val conn = runCatching {
            (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3_500
                readTimeout = 6_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
        }.getOrNull() ?: return null

        return try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun readFromCache(cacheKey: String, trackDurationMs: Long): LyricsResult? {
        val lrcFile = File(cacheDir, "$cacheKey.lrc")
        if (lrcFile.isFile && lrcFile.length() in 1L..MAX_CACHE_BYTES) {
            val content = runCatching { lrcFile.readText(Charsets.UTF_8) }.getOrNull()
            if (!content.isNullOrBlank()) {
                val durFile = File(cacheDir, "$cacheKey.dur")
                val cachedDurationSec = if (durFile.isFile) {
                    runCatching { durFile.readText(Charsets.UTF_8).trim().toIntOrNull() }.getOrNull()
                } else {
                    null
                }
                val lines = LrcParser.parseScaled(content, trackDurationMs, cachedDurationSec)
                if (LrcParser.isSynced(lines)) {
                    return LyricsResult(lines, LyricsSource.LRCLIB_SYNCED, isSynced = true)
                }
            }
        }
        val txtFile = File(cacheDir, "$cacheKey.txt")
        if (txtFile.isFile && txtFile.length() in 1L..MAX_CACHE_BYTES) {
            val content = runCatching { txtFile.readText(Charsets.UTF_8) }.getOrNull()
            if (!content.isNullOrBlank()) {
                val lines = LrcParser.parseUnsynced(content)
                if (lines.isNotEmpty()) {
                    return LyricsResult(lines, LyricsSource.LRCLIB_PLAIN, isSynced = false)
                }
            }
        }
        val negFile = File(cacheDir, "$cacheKey.neg")
        if (negFile.isFile) {
            val age = System.currentTimeMillis() - negFile.lastModified()
            if (age in 0L until NEGATIVE_CACHE_TTL_MS) {
                return LyricsResult()
            }
            runCatching { negFile.delete() }
        }
        return null
    }

    private fun writeTextCache(target: File, content: String) {
        runCatching {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            target.writeText(content, Charsets.UTF_8)
        }
    }

    private fun writeNegativeCache(cacheKey: String) {
        runCatching {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            File(cacheDir, "$cacheKey.neg").writeText("0", Charsets.UTF_8)
        }
    }

    private fun cleanTitle(raw: String): String {
        return raw
            .replace(BRACKETED_FEAT_REGEX, " ")
            .replace(BRACKETED_UPLOAD_NOISE_REGEX, " ")
            .replace(PIPE_TAIL_REGEX, "")
            .replace(TRAILING_FEAT_REGEX, "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    private fun cleanArtist(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.equals("Unknown Artist", ignoreCase = true) || trimmed == "<unknown>") return ""
        return trimmed
            .replace(TOPIC_SUFFIX_REGEX, "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    private fun cleanAlbum(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.equals("Unknown Album", ignoreCase = true) || trimmed == "<unknown>") "" else trimmed
    }

    private fun buildCacheKey(title: String, artist: String, durationSec: Int?): String {
        val raw = "${title.lowercase(Locale.US)}|${artist.lowercase(Locale.US)}|${durationSec ?: 0}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun encodeQuery(params: Map<String, String>): String {
        return params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
    }

    private fun JsonObject.str(key: String): String {
        val el = this[key] ?: return ""
        return runCatching { el.jsonPrimitive.content }.getOrDefault("")
    }

    companion object {
        private const val BASE_URL = "https://lrclib.net/api"
        private val USER_AGENT =
            "Astral/${com.fahriadison.astral.BuildConfig.VERSION_NAME} (https://github.com/FahriAdison/Astral)"
        private const val TIGHT_DURATION_TOLERANCE_SEC = 3
        private const val MAX_DURATION_DRIFT_SEC = 10
        private const val MAX_CACHE_BYTES = 512L * 1024L
        private const val NEGATIVE_CACHE_TTL_MS = 6L * 3600L * 1000L

        internal fun selectBestCandidate(
            candidates: List<LrcLibHit>,
            targetTitle: String,
            targetArtist: String,
            durationSec: Int?,
        ): LrcLibHit? {
            val nonEmpty = candidates.filter { it.syncedLyrics.isNotBlank() || it.plainLyrics.isNotBlank() }
            if (nonEmpty.isEmpty()) return null

            val targetTitleTokens = tokenize(targetTitle)
            val targetArtistTokens = tokenize(targetArtist)
            // Prefer hits within bounded drift first; fall back to full set when all differ beyond 10s
            // so proportionally scaled / alternate masters still resolve instead of failing empty.
            val bounded = if (durationSec == null) {
                nonEmpty
            } else {
                nonEmpty.filter { hit ->
                    hit.durationSec == null || abs(hit.durationSec - durationSec) <= MAX_DURATION_DRIFT_SEC
                }.ifEmpty { nonEmpty }
            }

            return bounded.maxByOrNull { hit ->
                var score = 0.0
                score += tokenOverlap(targetTitleTokens, tokenize(hit.trackName)) * 70.0
                if (targetArtistTokens.isNotEmpty()) {
                    score += tokenOverlap(targetArtistTokens, tokenize(hit.artistName)) * 30.0
                }
                if (hit.syncedLyrics.isNotBlank()) score += 20.0
                if (durationSec != null && hit.durationSec != null) {
                    val diff = abs(hit.durationSec - durationSec)
                    if (diff <= TIGHT_DURATION_TOLERANCE_SEC) score += 50.0
                    score -= diff * 2.5
                }
                score
            }?.takeIf { best ->
                tokenOverlap(targetTitleTokens, tokenize(best.trackName)) >= 0.45
            }
        }

        private fun tokenize(text: String): Set<String> {
            return text.lowercase(Locale.US)
                .split(NON_WORD_REGEX)
                .filter { it.length >= 2 }
                .toSet()
        }

        private fun tokenOverlap(a: Set<String>, b: Set<String>): Double {
            if (a.isEmpty() || b.isEmpty()) return 0.0
            val matches = a.count { it in b }
            return matches.toDouble() / maxOf(a.size, b.size).toDouble()
        }

        private val BRACKETED_FEAT_REGEX = Regex("""[\[(]\s*(?:feat\.?|ft\.?|featuring|with)\s+[^)\]]+[\])]""", RegexOption.IGNORE_CASE)
        private val BRACKETED_UPLOAD_NOISE_REGEX = Regex("""[\[(]\s*(?:official\s*(?:music\s*)?(?:video|audio|lyric\s*video|lyrics|visualizer)|lyrics?|hd|hq|4k|full\s*song)\s*[\])]""", RegexOption.IGNORE_CASE)
        private val TRAILING_FEAT_REGEX = Regex("""\s+(?:feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE)
        private val PIPE_TAIL_REGEX = Regex("""\s*\|.*$""")
        private val TOPIC_SUFFIX_REGEX = Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE)
        private val MULTI_SPACE_REGEX = Regex("""\s{2,}""")
        private val NON_WORD_REGEX = Regex("""[^\p{L}\p{N}]+""")
    }
}
