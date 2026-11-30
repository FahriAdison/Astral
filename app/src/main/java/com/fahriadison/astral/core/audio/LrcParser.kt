package com.fahriadison.astral.core.audio

import com.fahriadison.astral.core.model.LyricLine

object LrcParser {

    private val timeTagRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val offsetRegex = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val metadataTagRegex = Regex("""^\[(?:ti|ar|al|au|by|re|ve|length|offset):.*]$""", RegexOption.IGNORE_CASE)
    private val inlineWordTagRegex = Regex("""<\d{1,3}:\d{2}(?:[.:]\d{1,3})?>""")

    fun isSynced(lines: List<LyricLine>): Boolean = lines.any { it.timeMs >= 0L }

    fun parse(rawContent: String): List<LyricLine> {
        val cleaned = rawContent.removePrefix("\uFEFF")
        if (cleaned.isBlank()) return emptyList()

        var offsetMs = 0L
        val entries = ArrayList<LyricLine>()

        for (rawLine in cleaned.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue

            val offsetMatch = offsetRegex.matchEntire(trimmed)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                continue
            }

            val matches = timeTagRegex.findAll(trimmed).toList()
            if (matches.isEmpty()) continue

            val lastTagEnd = matches.last().range.last + 1
            val rawLyricText = trimmed.substring(lastTagEnd)
                .replace(inlineWordTagRegex, "")
                .trim()

            if (rawLyricText.isEmpty()) continue

            for (match in matches) {
                val minutes = match.groupValues[1].toLongOrNull() ?: continue
                val seconds = match.groupValues[2].toLongOrNull() ?: continue
                val fractionStr = match.groupValues[3]
                val millis = when (fractionStr.length) {
                    0 -> 0L
                    1 -> (fractionStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fractionStr.toLongOrNull() ?: 0L) * 10L
                    else -> fractionStr.take(3).toLongOrNull() ?: 0L
                }
                val timestampMs = (minutes * 60_000L + seconds * 1_000L + millis - offsetMs)
                    .coerceAtLeast(0L)
                entries.add(LyricLine(timeMs = timestampMs, text = rawLyricText))
            }
        }

        return entries
            .sortedBy { it.timeMs }
            .distinctBy { it.timeMs to it.text }
    }

    fun parseUnsynced(rawContent: String): List<LyricLine> {
        val cleaned = rawContent.removePrefix("\uFEFF")
        if (cleaned.isBlank()) return emptyList()
        return cleaned.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !metadataTagRegex.matches(it) }
            .map { LyricLine(timeMs = -1L, text = it) }
            .toList()
    }

    fun findActiveLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty() || !isSynced(lines)) return -1
        var low = 0
        var high = lines.lastIndex
        var result = -1

        while (low <= high) {
            val mid = (low + high) ushr 1
            val timeMs = lines[mid].timeMs
            if (timeMs in 0L..positionMs) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }
}
