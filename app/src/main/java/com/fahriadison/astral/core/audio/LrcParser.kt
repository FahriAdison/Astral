package com.fahriadison.astral.core.audio

import com.fahriadison.astral.core.model.LyricLine
import kotlin.math.abs
import kotlin.math.roundToLong

object LrcParser {

    private const val TIGHT_DURATION_TOLERANCE_MS = 3_000L
    private const val MIN_DURATION_SCALE_RATIO = 0.9
    private const val MAX_DURATION_SCALE_RATIO = 1.1

    private val timeTagRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val offsetRegex = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val metadataTagRegex = Regex("""^\[(?:ti|ar|al|au|by|re|ve|length|offset):.*]$""", RegexOption.IGNORE_CASE)
    private val inlineWordTagRegex = Regex("""<\d{1,3}:\d{2}(?:[.:]\d{1,3})?>""")

    fun isSynced(lines: List<LyricLine>): Boolean = lines.any { it.timeMs >= 0L }

    /**
     * Returns proportional timestamp scale factor (`trackDuration / lyricDuration`) when
     * duration drifts past tight tolerance (> 3s) and the ratio stays within 0.9..1.1.
     */
    fun resolveDurationScaleFactor(trackDurationMs: Long, lyricDurationSec: Int?): Double {
        if (trackDurationMs <= 0L || lyricDurationSec == null || lyricDurationSec <= 0) {
            return 1.0
        }
        val lyricDurationMs = lyricDurationSec * 1_000L
        if (abs(trackDurationMs - lyricDurationMs) <= TIGHT_DURATION_TOLERANCE_MS) {
            return 1.0
        }
        val ratio = trackDurationMs.toDouble() / lyricDurationMs.toDouble()
        return if (ratio in MIN_DURATION_SCALE_RATIO..MAX_DURATION_SCALE_RATIO) ratio else 1.0
    }

    fun parseScaled(
        rawContent: String,
        trackDurationMs: Long,
        lyricDurationSec: Int?,
    ): List<LyricLine> {
        val scale = resolveDurationScaleFactor(trackDurationMs, lyricDurationSec)
        return parseWithTimeScale(rawContent, scale)
    }

    fun parse(rawContent: String): List<LyricLine> = parseWithTimeScale(rawContent, timeScale = 1.0)

    fun parseWithTimeScale(rawContent: String, timeScale: Double): List<LyricLine> {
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
                val rawTagMs = minutes * 60_000L + seconds * 1_000L + millis
                val scaledTagMs = if (timeScale == 1.0) rawTagMs else (rawTagMs * timeScale).roundToLong()
                // Manual [offset:] is subtracted after proportional scaling so user sync tweaks stay intact.
                val timestampMs = (scaledTagMs - offsetMs).coerceAtLeast(0L)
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
