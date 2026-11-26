package com.fahriadison.astral.core.source

import java.util.Locale

object AudioFileFilter {

    val supportedExtensions: Set<String> = setOf(
        "mp3",
        "flac",
        "wav",
        "ogg",
        "oga",
        "opus",
        "m4a",
        "aac",
        "alac",
        "aiff",
        "aif",
        "wv",
        "wma",
        "webm",
    )

    private val supportedMimeTypes: Set<String> = setOf(
        "audio/mpeg",
        "audio/mp3",
        "audio/flac",
        "audio/x-flac",
        "audio/wav",
        "audio/x-wav",
        "audio/vnd.wave",
        "audio/ogg",
        "application/ogg",
        "audio/opus",
        "audio/mp4",
        "audio/x-m4a",
        "audio/aac",
        "audio/alac",
        "audio/aiff",
        "audio/x-aiff",
        "audio/x-wavpack",
        "audio/x-ms-wma",
        "audio/webm",
    )

    fun isSupportedAudioFile(fileNameOrPath: String, mimeType: String?): Boolean {
        val ext = extractExtension(fileNameOrPath)
        if (ext != null) {
            return ext in supportedExtensions
        }
        val normalizedMime = mimeType?.trim()?.lowercase(Locale.US)
        return normalizedMime != null && normalizedMime in supportedMimeTypes
    }

    fun meetsDurationFilter(durationMs: Long, minDurationSeconds: Int): Boolean {
        val minDurationMs = minDurationSeconds.coerceAtLeast(0) * 1000L
        return durationMs >= minDurationMs
    }

    fun isFolderAllowed(
        folderPath: String,
        includedFolders: Set<String>,
        excludedFolders: Set<String>,
    ): Boolean {
        val normalizedPath = normalizePath(folderPath)
        if (normalizedPath.isEmpty()) return false

        val isExcluded = excludedFolders.any { rawExcluded ->
            val excluded = normalizePath(rawExcluded)
            excluded.isNotEmpty() && isSameOrSubpath(normalizedPath, excluded)
        }
        if (isExcluded) return false

        if (includedFolders.isEmpty()) return true

        return includedFolders.any { rawIncluded ->
            val included = normalizePath(rawIncluded)
            included.isNotEmpty() && isSameOrSubpath(normalizedPath, included)
        }
    }

    fun inferCodecLabel(fileNameOrPath: String, mimeType: String?): String {
        val ext = extractExtension(fileNameOrPath)
        if (ext != null && ext in supportedExtensions) {
            return when (ext) {
                "oga" -> "OGG"
                "aif" -> "AIFF"
                "wv" -> "WV"
                else -> ext.uppercase(Locale.US)
            }
        }
        val normalizedMime = mimeType?.trim()?.lowercase(Locale.US).orEmpty()
        return when {
            normalizedMime.contains("flac") -> "FLAC"
            normalizedMime.contains("mpeg") || normalizedMime.contains("mp3") -> "MP3"
            normalizedMime.contains("opus") -> "OPUS"
            normalizedMime.contains("alac") -> "ALAC"
            normalizedMime.contains("aac") -> "AAC"
            normalizedMime.contains("mp4") || normalizedMime.contains("m4a") -> "M4A"
            normalizedMime.contains("wav") -> "WAV"
            normalizedMime.contains("ogg") -> "OGG"
            else -> "AUDIO"
        }
    }

    fun normalizePath(path: String): String {
        val trimmed = path.trim().replace('\\', '/')
        if (trimmed == "/") return "/"
        return trimmed.trimEnd('/')
    }

    private fun isSameOrSubpath(path: String, root: String): Boolean {
        if (root == "/") return path.startsWith("/")
        return path.equals(root, ignoreCase = true) || path.startsWith("$root/", ignoreCase = true)
    }

    private fun extractExtension(fileNameOrPath: String): String? {
        val name = fileNameOrPath.substringAfterLast('/').substringAfterLast('\\')
        val dotIndex = name.lastIndexOf('.')
        if (dotIndex <= 0 || dotIndex >= name.length - 1) return null
        return name.substring(dotIndex + 1).lowercase(Locale.US)
    }
}
