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
}
