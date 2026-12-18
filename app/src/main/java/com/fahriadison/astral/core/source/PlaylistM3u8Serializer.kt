package com.fahriadison.astral.core.source

import com.fahriadison.astral.core.model.Track
import java.net.URLDecoder

data class M3u8TrackEntry(
    val track: Track,
    val storageRelativePath: String? = null,
)

object PlaylistM3u8Serializer {

    fun sanitizePlaylistFileName(rawName: String): String {
        val cleaned = rawName.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim('.')
            .ifBlank { "playlist" }
        return if (cleaned.endsWith(".m3u8", ignoreCase = true)) cleaned else "$cleaned.m3u8"
    }

    fun buildM3u8Content(
        playlistName: String,
        entries: List<M3u8TrackEntry>,
        targetDirRelativePath: String? = null,
    ): String {
        val sb = StringBuilder()
        sb.append("#EXTM3U\n")
        val cleanTitle = stripLineBreaks(playlistName).ifBlank { "Astral Playlist" }
        sb.append("#PLAYLIST:").append(cleanTitle).append('\n')
        entries.forEach { entry ->
            val t = entry.track
            val durationSec = (t.durationMs / 1000L).coerceAtLeast(-1L)
            val artist = stripLineBreaks(t.artist).ifBlank { "Unknown Artist" }
            val title = stripLineBreaks(t.title).ifBlank { "Unknown Track" }
            val location = resolveSafeLocation(
                track = t,
                storageRelativePath = entry.storageRelativePath,
                targetDirRelativePath = targetDirRelativePath,
            )
            if (location.isNotBlank()) {
                sb.append("#EXTINF:").append(durationSec).append(',').append(artist).append(" - ").append(title).append('\n')
                sb.append(location).append('\n')
            }
        }
        return sb.toString()
    }

    fun resolveSafeLocation(
        track: Track,
        storageRelativePath: String? = null,
        targetDirRelativePath: String? = null,
    ): String {
        if (track.isOnline) {
            return stripLineBreaks(track.uri)
        }
        val normalizedTarget = normalizeStorageRelativePath(storageRelativePath)
            ?: normalizeStorageRelativePath(fallbackRelativeFromFolder(track))
            ?: return stripLineBreaks(track.uri)

        val normalizedBase = targetDirRelativePath?.let(::sanitizePosixSegments)?.takeIf { it.isNotEmpty() }
            ?: return normalizedTarget.joinToString("/")

        return computeSafeRelativePath(
            targetSegments = normalizedTarget,
            baseDirSegments = normalizedBase,
        )
    }

    fun extractPrimaryDirFromSafUri(uriString: String): String? {
        val decoded = runCatching { URLDecoder.decode(uriString, "UTF-8") }.getOrDefault(uriString)
        val marker = "primary:"
        val idx = decoded.lastIndexOf(marker)
        if (idx < 0) return null
        val relFile = decoded.substring(idx + marker.length).substringBefore('?').substringBefore('#')
        val parent = relFile.substringBeforeLast('/', missingDelimiterValue = "")
        val segments = sanitizePosixSegments(parent)
        return segments?.takeIf { it.isNotEmpty() }?.joinToString("/")
    }

    internal fun computeSafeRelativePath(
        targetSegments: List<String>,
        baseDirSegments: List<String>,
    ): String {
        if (targetSegments.isEmpty()) return ""
        var common = 0
        val maxCommon = minOf(baseDirSegments.size, targetSegments.size - 1)
        while (common < maxCommon && baseDirSegments[common].equals(targetSegments[common], ignoreCase = true)) {
            common++
        }
        val upCount = (baseDirSegments.size - common).coerceIn(0, baseDirSegments.size)
        val parts = ArrayList<String>(upCount + (targetSegments.size - common))
        repeat(upCount) { parts.add("..") }
        parts.addAll(targetSegments.drop(common))
        return parts.joinToString("/")
    }

    internal fun normalizeStorageRelativePath(raw: String?): List<String>? {
        if (raw.isNullOrBlank()) return null
        var normalized = raw.replace('\\', '/').trim()
        normalized = normalized.removePrefix("file://")
        val primaryPrefixes = listOf("/storage/emulated/0/", "/sdcard/", "primary:")
        for (prefix in primaryPrefixes) {
            if (normalized.startsWith(prefix, ignoreCase = true)) {
                normalized = normalized.substring(prefix.length)
                break
            }
        }
        // Reject raw URIs such as content:// or traversal attempts outside storage root.
        if (normalized.contains("://")) return null
        val segments = sanitizePosixSegments(normalized) ?: return null
        return segments.takeIf { it.isNotEmpty() }
    }

    private fun sanitizePosixSegments(raw: String): List<String>? {
        val parts = raw.replace('\\', '/').split('/')
        val clean = ArrayList<String>(parts.size)
        for (seg in parts) {
            val s = seg.trim()
            if (s.isEmpty() || s == ".") continue
            if (s == ".." || s.contains('\u0000')) return null
            clean.add(s)
        }
        return clean
    }

    private fun fallbackRelativeFromFolder(track: Track): String? {
        val folder = track.folderPath.trim().trim('/')
        val name = track.title.trim().replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        if (folder.isEmpty() || folder == "Root" || folder.startsWith("Online", ignoreCase = true)) {
            return null
        }
        return if (name.isNotBlank()) "$folder/$name" else folder
    }

    private fun stripLineBreaks(raw: String): String =
        raw.replace('\r', ' ').replace('\n', ' ').trim()

    private const val MAX_IMPORT_ENTRIES = 10_000
    private const val MAX_IMPORT_CHARS = 5 * 1024 * 1024

    fun parseM3u8Content(
        rawContent: String,
        fallbackName: String = "Imported Playlist",
    ): M3u8ImportDocument {
        val bounded = if (rawContent.length > MAX_IMPORT_CHARS) {
            rawContent.substring(0, MAX_IMPORT_CHARS)
        } else {
            rawContent
        }
        val cleaned = bounded.removePrefix("\uFEFF")
        if (cleaned.isBlank()) {
            return M3u8ImportDocument(playlistName = fallbackName, entries = emptyList())
        }

        var playlistName: String? = null
        var pendingExtInfTitle: String? = null
        var pendingExtInfArtist: String? = null
        var pendingDurationSec: Int? = null
        val entries = ArrayList<M3u8ParsedEntry>()

        for (rawLine in cleaned.lineSequence()) {
            if (entries.size >= MAX_IMPORT_ENTRIES) break
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#PLAYLIST:", ignoreCase = true)) {
                val parsedName = line.substringAfter(':').trim()
                if (parsedName.isNotEmpty()) {
                    playlistName = parsedName
                }
                continue
            }

            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val payload = line.substringAfter(':')
                val commaIdx = payload.indexOf(',')
                val durPart = if (commaIdx >= 0) payload.substring(0, commaIdx).trim() else payload.trim()
                pendingDurationSec = durPart.toIntOrNull()?.takeIf { it >= 0 }
                val displayPart = if (commaIdx >= 0) payload.substring(commaIdx + 1).trim() else ""
                if (displayPart.isNotEmpty()) {
                    val dashIdx = displayPart.indexOf(" - ")
                    if (dashIdx > 0) {
                        pendingExtInfArtist = displayPart.substring(0, dashIdx).trim().ifEmpty { null }
                        pendingExtInfTitle = displayPart.substring(dashIdx + 3).trim().ifEmpty { null }
                    } else {
                        pendingExtInfArtist = null
                        pendingExtInfTitle = displayPart
                    }
                }
                continue
            }

            if (line.startsWith("#")) continue

            val decodedLocation = if (line.contains('%')) {
                runCatching { URLDecoder.decode(line, "UTF-8") }.getOrDefault(line)
            } else {
                line
            }
            val normalizedLocation = decodedLocation.replace('\\', '/').trim()
            if (normalizedLocation.isNotEmpty()) {
                entries.add(
                    M3u8ParsedEntry(
                        rawLocation = normalizedLocation,
                        extInfTitle = pendingExtInfTitle,
                        extInfArtist = pendingExtInfArtist,
                        durationSec = pendingDurationSec,
                    )
                )
            }
            pendingExtInfTitle = null
            pendingExtInfArtist = null
            pendingDurationSec = null
        }

        return M3u8ImportDocument(
            playlistName = playlistName ?: fallbackName,
            entries = entries,
        )
    }
}

data class M3u8ParsedEntry(
    val rawLocation: String,
    val extInfTitle: String? = null,
    val extInfArtist: String? = null,
    val durationSec: Int? = null,
)

data class M3u8ImportDocument(
    val playlistName: String,
    val entries: List<M3u8ParsedEntry>,
)
